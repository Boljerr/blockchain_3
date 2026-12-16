package lt.vu.transitticket.ui.passenger

import androidx.compose.foundation.lazy.grid.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.SentimentSatisfied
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
import lt.vu.transitticket.chain.Fine
import lt.vu.transitticket.chain.FineStatus
import lt.vu.transitticket.ui.ChainViewModel
import lt.vu.transitticket.ui.components.CardGrid
import lt.vu.transitticket.ui.components.ConfirmDialog
import lt.vu.transitticket.ui.components.DisabledReason
import lt.vu.transitticket.ui.components.EmptyState
import lt.vu.transitticket.ui.components.FineCard
import lt.vu.transitticket.ui.components.Refreshable
import lt.vu.transitticket.ui.components.fullSpan
import lt.vu.transitticket.util.toEth

class FinesViewModel(c: AppContainer) : ChainViewModel<List<Fine>>(c) {
    override suspend fun fetch(account: String) = c.reader.finesOf(account)
    fun pay(f: Fine) = act("Pay fine #${f.id}", Abi.payFine(f.id), f.amountWei)
}

@Composable
fun FinesScreen(account: String) {
    val vm = appViewModel { FinesViewModel(it) }
    val ui by vm.ui.collectAsStateWithLifecycle()
    val busy by vm.busy.collectAsStateWithLifecycle()
    LaunchedEffect(account) { vm.load(account) }
    var confirmPay by remember { mutableStateOf<Fine?>(null) }

    Refreshable(
        ui, vm::reload,
        isEmpty = { it.isEmpty() },
        empty = { EmptyState(Icons.Outlined.SentimentSatisfied, "No fines", "No fines. Keep it that way.") },
    ) { fines ->
        CardGrid {
            fullSpan {
                Text(
                    "Think this is wrong? Ask the operator to cancel it.",
                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            items(fines, key = { it.id }) { f ->
                FineCard(f) {
                    if (f.status == FineStatus.ISSUED) {
                        Button(onClick = { confirmPay = f }, enabled = !busy) { Text("Pay") }
                        DisabledReason(busy)
                    }
                }
            }
        }
    }

    confirmPay?.let { f ->
        ConfirmDialog(
            title = "Pay fine #${f.id}?",
            text = "Pay ${f.amountWei.toEth()} ETH to the transit contract. MetaMask also shows a small network fee.",
            confirmLabel = "Pay",
            onConfirm = { vm.pay(f); confirmPay = null },
            onDismiss = { confirmPay = null },
        )
    }
}
