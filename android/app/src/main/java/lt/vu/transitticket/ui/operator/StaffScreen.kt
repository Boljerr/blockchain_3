package lt.vu.transitticket.ui.operator

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Badge
import androidx.compose.material.icons.automirrored.outlined.ReceiptLong
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import lt.vu.transitticket.AppContainer
import lt.vu.transitticket.appViewModel
import lt.vu.transitticket.chain.Abi
import lt.vu.transitticket.chain.Fine
import lt.vu.transitticket.chain.FineStatus
import lt.vu.transitticket.ui.ChainViewModel
import lt.vu.transitticket.ui.components.AddressText
import lt.vu.transitticket.ui.components.CardColumn
import lt.vu.transitticket.ui.components.CardGrid
import lt.vu.transitticket.ui.components.ConfirmDialog
import lt.vu.transitticket.ui.components.DisabledReason
import lt.vu.transitticket.ui.components.EmptyState
import lt.vu.transitticket.ui.components.EthText
import lt.vu.transitticket.ui.components.FineCard
import lt.vu.transitticket.ui.components.Refreshable
import lt.vu.transitticket.ui.components.ScanButton
import lt.vu.transitticket.ui.components.SectionTitle
import lt.vu.transitticket.ui.components.fullSpan
import lt.vu.transitticket.util.isAddress
import lt.vu.transitticket.util.parseEthToWei
import lt.vu.transitticket.util.sameAddress
import lt.vu.transitticket.util.shortAddress
import lt.vu.transitticket.util.toEth
import java.math.BigInteger

data class StaffData(val inspectors: List<String>, val operator: String, val fineAmountWei: BigInteger, val fines: List<Fine>)

class StaffViewModel(c: AppContainer) : ChainViewModel<StaffData>(c) {
    override suspend fun fetch(account: String) = StaffData(
        inspectors = c.reader.inspectors(),
        operator = c.reader.operator(),
        fineAmountWei = c.reader.funds().fineAmountWei,
        fines = c.reader.allFines(),
    )

    fun addInspector(a: String) = act("Add inspector ${a.shortAddress()}", Abi.addInspector(a))
    fun removeInspector(a: String) = act("Remove inspector ${a.shortAddress()}", Abi.removeInspector(a))
    fun setFineAmount(wei: BigInteger) = act("Set fine to ${wei.toEth()} ETH", Abi.setFineAmount(wei))
    fun cancelFine(f: Fine) = act("Cancel fine #${f.id}", Abi.cancelFine(f.id))
}

/** One pending confirmation at a time; null when no dialog is open. */
private data class Pending(val title: String, val text: String, val confirmLabel: String, val action: () -> Unit)

@Composable
fun StaffScreen(account: String) {
    val vm = appViewModel { StaffViewModel(it) }
    val ui by vm.ui.collectAsStateWithLifecycle()
    val busy by vm.busy.collectAsStateWithLifecycle()
    LaunchedEffect(account) { vm.load(account) }
    var pending by remember { mutableStateOf<Pending?>(null) }
    var newInspector by rememberSaveable { mutableStateOf("") }
    var fineText by rememberSaveable { mutableStateOf("") }

    Refreshable(ui, vm::reload) { d ->
        CardGrid {
            fullSpan { SectionTitle("Inspectors") }
            if (d.inspectors.isEmpty()) fullSpan { EmptyState(Icons.Outlined.Badge, "No inspectors", "Add one below.") }
            items(d.inspectors, key = { it }) { a ->
                CardColumn {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        AddressText(a, Modifier.weight(1f))
                        TextButton(onClick = {
                            pending = Pending("Remove inspector?", "${a.shortAddress()} can no longer check tickets or issue fines.", "Remove") { vm.removeInspector(a) }
                        }, enabled = !busy) { Text("Remove") }
                    }
                    DisabledReason(busy)
                }
            }
            fullSpan {
                CardColumn {
                    val address = newInspector.trim()
                    val invalid = address.isNotEmpty() && !isAddress(address)
                    OutlinedTextField(
                        newInspector, { newInspector = it }, label = { Text("New inspector address") }, singleLine = true,
                        isError = invalid,
                        supportingText = { if (invalid) Text("Not a valid Ethereum address. Check for typos.") },
                        trailingIcon = { ScanButton("Scan the inspector's QR code") { newInspector = it } },
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Button(onClick = {
                        val add = { vm.addInspector(address); newInspector = "" }
                        val warning = when {
                            sameAddress(address, d.operator) -> "This is the operator's address."
                            d.inspectors.any { sameAddress(it, address) } -> "${address.shortAddress()} is already an inspector."
                            else -> null
                        }
                        if (warning == null) add()
                        else pending = Pending("Add anyway?", "$warning The contract may reject it.", "Add", add)
                    }, enabled = isAddress(address) && !busy) { Text("Add") }
                    DisabledReason(busy)
                }
            }

            fullSpan { SectionTitle("Fine amount") }
            fullSpan {
                CardColumn {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Current:", style = MaterialTheme.typography.bodyLarge)
                        EthText(d.fineAmountWei, style = MaterialTheme.typography.bodyLarge)
                    }
                    val wei = parseEthToWei(fineText)
                    OutlinedTextField(
                        fineText, { fineText = it }, label = { Text("New amount (ETH)") }, singleLine = true,
                        isError = fineText.isNotEmpty() && wei == null,
                        supportingText = { if (fineText.isNotEmpty() && wei == null) Text("An amount above 0, like 0.01") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = ImeAction.Done),
                        modifier = Modifier.fillMaxWidth(),
                    )
                    OutlinedButton(onClick = { vm.setFineAmount(wei!!); fineText = "" }, enabled = wei != null && !busy) { Text("Save") }
                    DisabledReason(busy)
                }
            }

            fullSpan { SectionTitle("Fines") }
            if (d.fines.isEmpty()) fullSpan { EmptyState(Icons.AutoMirrored.Outlined.ReceiptLong, "No fines", "Fines issued by inspectors appear here.") }
            items(d.fines, key = { "fine-${it.id}" }) { f ->
                FineCard(f) {
                    if (f.status == FineStatus.ISSUED) {
                        OutlinedButton(onClick = {
                            pending = Pending(
                                "Cancel fine #${f.id}?",
                                "Cancel fine #${f.id} for ${f.passenger.shortAddress()}? This is the appeal path.",
                                "Cancel fine",
                            ) { vm.cancelFine(f) }
                        }, enabled = !busy) { Text("Cancel fine") }
                        DisabledReason(busy)
                    }
                }
            }
        }
    }

    pending?.let { p ->
        ConfirmDialog(p.title, p.text, p.confirmLabel, onConfirm = { p.action(); pending = null }, onDismiss = { pending = null })
    }
}
