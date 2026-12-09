package lt.vu.transitticket.ui.operator

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.ConfirmationNumber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import lt.vu.transitticket.AppContainer
import lt.vu.transitticket.appViewModel
import lt.vu.transitticket.chain.Abi
import lt.vu.transitticket.chain.TicketType
import lt.vu.transitticket.ui.ChainViewModel
import lt.vu.transitticket.ui.components.CardColumn
import lt.vu.transitticket.ui.components.CardGrid
import lt.vu.transitticket.ui.components.DisabledReason
import lt.vu.transitticket.ui.components.EmptyState
import lt.vu.transitticket.ui.components.EthText
import lt.vu.transitticket.ui.components.Refreshable
import lt.vu.transitticket.util.formatDuration
import lt.vu.transitticket.util.parseEthToWei
import java.math.BigInteger

class TicketTypesViewModel(c: AppContainer) : ChainViewModel<List<TicketType>>(c) {
    override suspend fun fetch(account: String) = c.reader.ticketTypes()

    fun setActive(t: TicketType, on: Boolean) =
        act(if (on) "Put ${t.name} on sale" else "Take ${t.name} off sale", Abi.setTicketTypeActive(t.id, on))

    fun add(name: String, priceWei: BigInteger, minutes: Long) =
        act("Add ticket type $name", Abi.addTicketType(name, priceWei, minutes * 60))
}

@Composable
fun TicketTypesScreen(account: String) {
    val vm = appViewModel { TicketTypesViewModel(it) }
    val ui by vm.ui.collectAsStateWithLifecycle()
    val busy by vm.busy.collectAsStateWithLifecycle()
    LaunchedEffect(account) { vm.load(account) }
    var adding by rememberSaveable { mutableStateOf(false) }

    Box {
        Refreshable(
            ui, vm::reload,
            isEmpty = { it.isEmpty() },
            empty = { EmptyState(Icons.Outlined.ConfirmationNumber, "No ticket types", "Add the first one with Add type.") },
        ) { types ->
            CardGrid {
                items(types, key = { it.id }) { t ->
                    CardColumn {
                        Text(t.name, style = MaterialTheme.typography.titleMedium)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            EthText(t.priceWei, style = MaterialTheme.typography.bodyMedium)
                            Text("· valid ${formatDuration(t.validitySeconds)}", style = MaterialTheme.typography.bodyMedium)
                        }
                        Row(
                            Modifier.toggleable(value = t.active, enabled = !busy, role = Role.Switch) { vm.setActive(t, it) },
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text("On sale", Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
                            Switch(checked = t.active, onCheckedChange = null, enabled = !busy)
                        }
                        DisabledReason(busy)
                    }
                }
            }
        }
        ExtendedFloatingActionButton(
            onClick = { adding = true },
            icon = { Icon(Icons.Outlined.Add, contentDescription = null) },
            text = { Text("Add type") },
            modifier = Modifier.align(Alignment.BottomEnd).padding(16.dp),
        )
    }

    if (adding) AddTypeDialog(busy, onSave = { n, p, m -> vm.add(n, p, m); adding = false }, onDismiss = { adding = false })
}

@Composable
private fun AddTypeDialog(busy: Boolean, onSave: (String, BigInteger, Long) -> Unit, onDismiss: () -> Unit) {
    var name by rememberSaveable { mutableStateOf("") }
    var price by rememberSaveable { mutableStateOf("") }
    var minutes by rememberSaveable { mutableStateOf("") }
    val nameOk = name.trim().length in 1..32
    val priceWei = parseEthToWei(price)
    val mins = minutes.toLongOrNull()?.takeIf { it in 1..525_600 }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("New ticket type") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                OutlinedTextField(
                    name, { name = it }, label = { Text("Name") }, singleLine = true,
                    isError = name.isNotEmpty() && !nameOk,
                    supportingText = { if (name.isNotEmpty() && !nameOk) Text("1 to 32 characters") },
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Next),
                )
                OutlinedTextField(
                    price, { price = it }, label = { Text("Price (ETH)") }, singleLine = true,
                    isError = price.isNotEmpty() && priceWei == null,
                    supportingText = { if (price.isNotEmpty() && priceWei == null) Text("An amount above 0, like 0.001") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = ImeAction.Next),
                )
                OutlinedTextField(
                    minutes, { minutes = it }, label = { Text("Validity (minutes)") }, singleLine = true,
                    isError = minutes.isNotEmpty() && mins == null,
                    supportingText = { if (minutes.isNotEmpty() && mins == null) Text("Whole minutes from 1 to 525,600") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Done),
                )
                DisabledReason(busy)
            }
        },
        confirmButton = {
            TextButton(
                onClick = { onSave(name.trim(), priceWei!!, mins!!) },
                enabled = nameOk && priceWei != null && mins != null && !busy,
            ) { Text("Save") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}
