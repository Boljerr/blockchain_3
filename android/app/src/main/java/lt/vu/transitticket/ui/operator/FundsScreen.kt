package lt.vu.transitticket.ui.operator

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.TaskAlt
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
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import lt.vu.transitticket.AppContainer
import lt.vu.transitticket.appViewModel
import lt.vu.transitticket.chain.Abi
import lt.vu.transitticket.chain.DisplayStatus
import lt.vu.transitticket.chain.Funds
import lt.vu.transitticket.chain.Ticket
import lt.vu.transitticket.ui.ChainViewModel
import lt.vu.transitticket.ui.components.CardColumn
import lt.vu.transitticket.ui.components.CardGrid
import lt.vu.transitticket.ui.components.ConfirmDialog
import lt.vu.transitticket.ui.components.DisabledReason
import lt.vu.transitticket.ui.components.EmptyState
import lt.vu.transitticket.ui.components.EthText
import lt.vu.transitticket.ui.components.Refreshable
import lt.vu.transitticket.ui.components.SectionTitle
import lt.vu.transitticket.ui.components.fullSpan
import lt.vu.transitticket.util.formatDateTime
import lt.vu.transitticket.util.parseEthToWei
import lt.vu.transitticket.util.toEth
import java.math.BigInteger

data class FundsData(val funds: Funds, val toSettle: List<Ticket>)

class FundsViewModel(c: AppContainer) : ChainViewModel<FundsData>(c) {
    override suspend fun fetch(account: String): FundsData {
        val funds = c.reader.funds()
        val now = c.reader.chainNow()
        val ready = c.reader.allTickets().filter {
            it.status == DisplayStatus.PURCHASED && !it.settled && now >= it.purchasedAt + funds.refundWindowSeconds
        }
        return FundsData(funds, ready)
    }

    fun settle(t: Ticket) = act("Settle ticket #${t.id}", Abi.settle(t.id))
    fun withdraw(wei: BigInteger) = act("Withdraw ${wei.toEth()} ETH", Abi.withdraw(wei))
}

@Composable
fun FundsScreen(account: String) {
    val vm = appViewModel { FundsViewModel(it) }
    val ui by vm.ui.collectAsStateWithLifecycle()
    val busy by vm.busy.collectAsStateWithLifecycle()
    LaunchedEffect(account) { vm.load(account) }
    var confirmWithdraw by remember { mutableStateOf<BigInteger?>(null) }

    Refreshable(ui, vm::reload) { d ->
        val f = d.funds
        CardGrid {
            fullSpan {
                CardColumn {
                    Figure("Earned", f.earnedWei)
                    Figure("Refundable", f.refundableWei)
                    Figure("Contract balance", f.balanceWei)
                    val ok = f.balanceWei == f.earnedWei + f.refundableWei
                    Text(
                        if (ok) "Balance = earned + refundable ✓" else "Balance ≠ earned + refundable ✗",
                        style = MaterialTheme.typography.labelMedium,
                        color = if (ok) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
                    )
                }
            }
            fullSpan {
                CardColumn {
                    // Prefilled with everything earned; reset whenever earnings change
                    var amount by rememberSaveable(f.earnedWei) { mutableStateOf(f.earnedWei.toEth()) }
                    val wei = parseEthToWei(amount)
                    val error = when {
                        amount.isEmpty() -> null
                        wei == null -> "An amount above 0"
                        wei > f.earnedWei -> "Only ${f.earnedWei.toEth()} ETH is available"
                        else -> null
                    }
                    OutlinedTextField(
                        amount, { amount = it }, label = { Text("Withdraw (ETH)") }, singleLine = true,
                        isError = error != null,
                        supportingText = { error?.let { Text(it) } },
                        trailingIcon = { TextButton(onClick = { amount = f.earnedWei.toEth() }) { Text("Max") } },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = ImeAction.Done),
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Button(onClick = { confirmWithdraw = wei }, enabled = wei != null && error == null && !busy) { Text("Withdraw") }
                    DisabledReason(busy, if (f.earnedWei.signum() == 0) "Nothing earned to withdraw yet." else null)
                }
            }
            fullSpan { SectionTitle("Ready to settle") }
            if (d.toSettle.isEmpty()) fullSpan { EmptyState(Icons.Outlined.TaskAlt, "Nothing to settle", "Tickets appear here once their refund period has ended.") }
            items(d.toSettle, key = { it.id }) { t ->
                CardColumn {
                    Text("Ticket #${t.id}", style = MaterialTheme.typography.titleMedium)
                    EthText(t.paidWei, style = MaterialTheme.typography.bodyMedium)
                    Text("Bought ${formatDateTime(t.purchasedAt)}", style = MaterialTheme.typography.bodyMedium)
                    OutlinedButton(onClick = { vm.settle(t) }, enabled = !busy) { Text("Settle") }
                    DisabledReason(busy)
                }
            }
        }
    }

    confirmWithdraw?.let { wei ->
        ConfirmDialog(
            title = "Withdraw ${wei.toEth()} ETH?",
            text = "${wei.toEth()} ETH of earnings goes to the operator account.",
            confirmLabel = "Withdraw",
            onConfirm = { vm.withdraw(wei); confirmWithdraw = null },
            onDismiss = { confirmWithdraw = null },
        )
    }
}

@Composable
private fun Figure(label: String, wei: BigInteger) = Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
    Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
    EthText(wei, style = MaterialTheme.typography.titleMedium)
}
