package lt.vu.transitticket.ui.inspector

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.automirrored.outlined.ReceiptLong
import androidx.compose.material.icons.outlined.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import lt.vu.transitticket.AppContainer
import lt.vu.transitticket.appViewModel
import lt.vu.transitticket.chain.Abi
import lt.vu.transitticket.chain.Fine
import lt.vu.transitticket.ui.ChainViewModel
import lt.vu.transitticket.ui.components.AddressText
import lt.vu.transitticket.ui.components.CardGrid
import lt.vu.transitticket.ui.components.ConfirmDialog
import lt.vu.transitticket.ui.components.DisabledReason
import lt.vu.transitticket.ui.components.EmptyState
import lt.vu.transitticket.ui.components.ErrorBanner
import lt.vu.transitticket.ui.components.FineCard
import lt.vu.transitticket.ui.components.LoadingBox
import lt.vu.transitticket.ui.components.Refreshable
import lt.vu.transitticket.ui.components.ScanButton
import lt.vu.transitticket.ui.components.SectionTitle
import lt.vu.transitticket.ui.components.fullSpan
import lt.vu.transitticket.ui.errorText
import lt.vu.transitticket.ui.theme.successColors
import lt.vu.transitticket.util.formatDuration
import lt.vu.transitticket.util.formatTime
import lt.vu.transitticket.util.isAddress
import lt.vu.transitticket.util.sameAddress
import lt.vu.transitticket.util.shortAddress
import lt.vu.transitticket.util.toEth
import java.math.BigInteger

data class InspectData(val myFines: List<Fine>, val fineAmountWei: BigInteger)
data class CheckResult(val address: String, val valid: Boolean, val validUntil: Long, val chainNow: Long)
data class InspectForm(val address: String = "", val checking: Boolean = false, val result: CheckResult? = null, val error: String? = null)

class InspectViewModel(c: AppContainer) : ChainViewModel<InspectData>(c) {
    private val _form = MutableStateFlow(InspectForm())
    val form = _form.asStateFlow()

    override suspend fun fetch(account: String) = InspectData(
        myFines = c.reader.allFines().filter { sameAddress(it.inspector, account) },
        fineAmountWei = c.reader.funds().fineAmountWei,
    )

    /** Editing the address clears the result, so "Issue fine" can only target the checked address. */
    fun onAddressChanged(text: String) { _form.value = InspectForm(address = text.trim()) }

    /** Free reads, no wallet involved. */
    fun check() {
        val address = _form.value.address
        if (!isAddress(address)) return
        viewModelScope.launch {
            _form.update { it.copy(checking = true, result = null, error = null) }
            try {
                val r = CheckResult(address, c.reader.hasValidTicket(address), c.reader.validUntil(address), c.reader.chainNow())
                _form.update { if (it.address == address) it.copy(checking = false, result = r) else it }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _form.update { it.copy(checking = false, error = errorText(e)) }
            }
        }
    }

    fun issueFine() {
        val address = _form.value.result?.takeIf { !it.valid }?.address ?: return
        act("Fine ${address.shortAddress()}", Abi.issueFine(address), onConfirmed = ::check)
    }
}

@Composable
fun InspectScreen(account: String) {
    val vm = appViewModel { InspectViewModel(it) }
    val ui by vm.ui.collectAsStateWithLifecycle()
    val form by vm.form.collectAsStateWithLifecycle()
    val busy by vm.busy.collectAsStateWithLifecycle()
    LaunchedEffect(account) { vm.load(account) }
    var confirmFine by remember { mutableStateOf(false) }

    Refreshable(ui, vm::reload) { d ->
        CardGrid {
            fullSpan { CheckForm(form, own = sameAddress(form.address, account), busy, vm::onAddressChanged, vm::check) { confirmFine = true } }
            fullSpan { SectionTitle("Fines you issued") }
            if (d.myFines.isEmpty()) fullSpan { EmptyState(Icons.AutoMirrored.Outlined.ReceiptLong, "No fines issued", "Fines you issue appear here.") }
            else items(d.myFines, key = { it.id }) { FineCard(it) }
        }
    }

    val result = form.result
    if (confirmFine && result != null) {
        ConfirmDialog(
            title = "Issue a fine?",
            text = "Fine ${result.address.shortAddress()} ${ui.data?.fineAmountWei?.toEth() ?: "?"} ETH for travelling without a valid ticket.",
            confirmLabel = "Issue fine",
            onConfirm = { vm.issueFine(); confirmFine = false },
            onDismiss = { confirmFine = false },
        )
    }
}

@Composable
private fun CheckForm(
    form: InspectForm, own: Boolean, busy: Boolean,
    onAddressChanged: (String) -> Unit, onCheck: () -> Unit, onIssueFine: () -> Unit,
) = Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
    val invalid = form.address.isNotEmpty() && !isAddress(form.address)
    OutlinedTextField(
        value = form.address,
        onValueChange = onAddressChanged,
        label = { Text("Passenger address") },
        singleLine = true,
        isError = invalid,
        supportingText = {
            when {
                invalid -> Text("Not a valid Ethereum address. Check for typos.")
                own -> Text("This is your own account")
            }
        },
        trailingIcon = { ScanButton("Scan the passenger's QR code", onAddressChanged) },
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
        keyboardActions = KeyboardActions(onSearch = { onCheck() }),
        modifier = Modifier.fillMaxWidth(),
    )
    Button(onClick = onCheck, enabled = isAddress(form.address) && !form.checking) { Text("Check") }
    form.error?.let { ErrorBanner(it, "Retry", onCheck) }
    if (form.checking) LoadingBox()
    form.result?.let { r ->
        ResultCard(r)
        if (!r.valid) {
            Button(
                onClick = onIssueFine, enabled = !busy,
                colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error, contentColor = MaterialTheme.colorScheme.onError),
            ) { Text("Issue fine") }
            DisabledReason(busy)
        }
    }
}

@Composable
private fun ResultCard(r: CheckResult) {
    val (container, content) = if (r.valid) successColors()
    else MaterialTheme.colorScheme.errorContainer to MaterialTheme.colorScheme.onErrorContainer
    Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = container, contentColor = content)) {
        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(if (r.valid) Icons.Outlined.CheckCircle else Icons.Outlined.Warning, contentDescription = null, Modifier.size(40.dp))
            Column(Modifier.padding(start = 16.dp)) {
                Text(if (r.valid) "Valid ticket" else "No valid ticket", style = MaterialTheme.typography.headlineSmall)
                if (r.valid) Text(
                    "Until ${formatTime(r.validUntil)} (${formatDuration(r.validUntil - r.chainNow)} left)",
                    style = MaterialTheme.typography.bodyLarge,
                )
                AddressText(r.address, style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
}
