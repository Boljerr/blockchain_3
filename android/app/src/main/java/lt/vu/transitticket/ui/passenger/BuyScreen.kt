package lt.vu.transitticket.ui.passenger

import androidx.compose.foundation.lazy.grid.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.RemoveShoppingCart
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import lt.vu.transitticket.AppContainer
import lt.vu.transitticket.appViewModel
import lt.vu.transitticket.chain.Abi
import lt.vu.transitticket.chain.TicketType
import lt.vu.transitticket.ui.ChainViewModel
import lt.vu.transitticket.ui.components.CardColumn
import lt.vu.transitticket.ui.components.CardGrid
import lt.vu.transitticket.ui.components.ConfirmDialog
import lt.vu.transitticket.ui.components.DisabledReason
import lt.vu.transitticket.ui.components.EmptyState
import lt.vu.transitticket.ui.components.EthText
import lt.vu.transitticket.ui.components.Refreshable
import lt.vu.transitticket.util.formatDuration
import lt.vu.transitticket.util.toEth

class BuyViewModel(c: AppContainer) : ChainViewModel<List<TicketType>>(c) {
    override suspend fun fetch(account: String) = c.reader.ticketTypes().filter { it.active }

    // The price always comes from the contract, never from a text field
    fun buy(t: TicketType, onBought: () -> Unit) = act("Buy ${t.name}", Abi.buyTicket(t.id), t.priceWei, onBought)
}

@Composable
fun BuyScreen(account: String, onBought: () -> Unit) {
    val vm = appViewModel { BuyViewModel(it) }
    val ui by vm.ui.collectAsStateWithLifecycle()
    val busy by vm.busy.collectAsStateWithLifecycle()
    LaunchedEffect(account) { vm.load(account) }
    var confirm by remember { mutableStateOf<TicketType?>(null) }

    Refreshable(
        ui, vm::reload,
        isEmpty = { it.isEmpty() },
        empty = { EmptyState(Icons.Outlined.RemoveShoppingCart, "No tickets on sale", "Ask the operator to put a ticket type on sale.") },
    ) { types ->
        CardGrid {
            items(types, key = { it.id }) { t ->
                CardColumn {
                    Text(t.name, style = MaterialTheme.typography.titleMedium)
                    EthText(t.priceWei, style = MaterialTheme.typography.bodyLarge)
                    Text("Valid for ${formatDuration(t.validitySeconds)} after activation", style = MaterialTheme.typography.bodyMedium)
                    Button(onClick = { confirm = t }, enabled = !busy) { Text("Buy") }
                    DisabledReason(busy)
                }
            }
        }
    }

    confirm?.let { t ->
        ConfirmDialog(
            title = "Buy ${t.name}?",
            text = "Buy ${t.name} for ${t.priceWei.toEth()} ETH? MetaMask also shows a small network fee.",
            confirmLabel = "Buy",
            onConfirm = { vm.buy(t, onBought); confirm = null },
            onDismiss = { confirm = null },
        )
    }
}
