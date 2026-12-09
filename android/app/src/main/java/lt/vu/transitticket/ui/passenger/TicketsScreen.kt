package lt.vu.transitticket.ui.passenger

import android.os.SystemClock
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ConfirmationNumber
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.delay
import lt.vu.transitticket.AppContainer
import lt.vu.transitticket.appViewModel
import lt.vu.transitticket.chain.Abi
import lt.vu.transitticket.chain.DisplayStatus
import lt.vu.transitticket.chain.Ticket
import lt.vu.transitticket.chain.TicketType
import lt.vu.transitticket.ui.ChainViewModel
import lt.vu.transitticket.ui.components.CardGrid
import lt.vu.transitticket.ui.components.ConfirmDialog
import lt.vu.transitticket.ui.components.DisabledReason
import lt.vu.transitticket.ui.components.EmptyState
import lt.vu.transitticket.ui.components.EthText
import lt.vu.transitticket.ui.components.Refreshable
import lt.vu.transitticket.ui.components.StatusChip
import lt.vu.transitticket.util.formatDateTime
import lt.vu.transitticket.util.formatDuration
import lt.vu.transitticket.util.formatTime
import lt.vu.transitticket.util.toEth
import java.math.BigInteger

data class TicketsData(
    val tickets: List<Ticket>,
    val types: Map<BigInteger, TicketType>,
    val refundWindow: Long,
    val chainNow: Long,                                     // chain time at load
    val loadedAt: Long = SystemClock.elapsedRealtime(),     // phone time at load
)

class TicketsViewModel(c: AppContainer) : ChainViewModel<TicketsData>(c) {
    override suspend fun fetch(account: String) = TicketsData(
        tickets = c.reader.ticketsOf(account),
        types = c.reader.ticketTypes().associateBy { it.id },
        refundWindow = c.reader.funds().refundWindowSeconds,
        chainNow = c.reader.chainNow(),
    )

    fun activate(t: Ticket) = act("Activate ticket #${t.id}", Abi.activate(t.id))
    fun refund(t: Ticket) = act("Refund ticket #${t.id}", Abi.refund(t.id))
}

@Composable
fun TicketsScreen(account: String) {
    val vm = appViewModel { TicketsViewModel(it) }
    val ui by vm.ui.collectAsStateWithLifecycle()
    val busy by vm.busy.collectAsStateWithLifecycle()
    LaunchedEffect(account) { vm.load(account) }          // reloads when MetaMask switches account
    var confirmRefund by remember { mutableStateOf<Ticket?>(null) }

    Refreshable(
        ui, vm::reload,
        isEmpty = { it.tickets.isEmpty() },
        empty = { EmptyState(Icons.Outlined.ConfirmationNumber, "No tickets yet", "Buy one on the Buy tab.") },
    ) { d ->
        // Chain clock that keeps ticking between loads
        val now by produceState(d.chainNow, d) {
            while (true) {
                value = d.chainNow + (SystemClock.elapsedRealtime() - d.loadedAt) / 1000
                delay(1_000)
            }
        }
        // A deadline passed since the load: reload once instead of counting below zero
        val crossed = d.tickets.filter {
            (it.status == DisplayStatus.PURCHASED && it.purchasedAt + d.refundWindow in (d.chainNow + 1)..now) ||
                (it.status == DisplayStatus.ACTIVE && it.expiresAt <= now)
        }.map { it.id }
        LaunchedEffect(crossed) { if (crossed.isNotEmpty()) vm.reload() }

        CardGrid {
            items(d.tickets, key = { it.id }) { t ->
                TicketCard(
                    ticket = t,
                    typeName = d.types[t.typeId]?.name ?: "Ticket",
                    now = now,
                    refundDeadline = t.purchasedAt + d.refundWindow,
                    busy = busy,
                    onActivate = { vm.activate(t) },
                    onRefund = { confirmRefund = t },
                )
            }
        }
    }

    confirmRefund?.let { t ->
        ConfirmDialog(
            title = "Refund ticket #${t.id}?",
            text = "${t.paidWei.toEth()} ETH goes back to your account. The ticket can no longer be used.",
            confirmLabel = "Refund",
            onConfirm = { vm.refund(t); confirmRefund = null },
            onDismiss = { confirmRefund = null },
        )
    }
}

private fun left(seconds: Long) = if (seconds > 0) formatDuration(seconds) else "updating…"

@Composable
private fun TicketCard(
    ticket: Ticket, typeName: String, now: Long, refundDeadline: Long, busy: Boolean,
    onActivate: () -> Unit, onRefund: () -> Unit,
) = Card(Modifier.fillMaxWidth()) {
    val t = ticket
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(typeName, style = MaterialTheme.typography.titleMedium)
            Text("#${t.id}", style = MaterialTheme.typography.labelMedium, color = muted, modifier = Modifier.weight(1f))
            StatusChip(t.status)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            EthText(t.paidWei, style = MaterialTheme.typography.bodyMedium)
            Text("· Bought ${formatDateTime(t.purchasedAt)}", style = MaterialTheme.typography.bodyMedium, color = muted)
        }
        val refundOpen = now < refundDeadline && !t.settled
        when (t.status) {
            DisplayStatus.PURCHASED -> Text(
                if (refundOpen) "Refundable for ${left(refundDeadline - now)}" else "Refund period ended. You can still activate it.",
                style = MaterialTheme.typography.bodyMedium,
            )
            DisplayStatus.ACTIVE -> Text(
                "Valid for ${left(t.expiresAt - now)}, until ${formatTime(t.expiresAt)}",
                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.primary,
            )
            DisplayStatus.EXPIRED -> Text("Expired ${formatDateTime(t.expiresAt)}", style = MaterialTheme.typography.bodyMedium)
            DisplayStatus.REFUNDED -> Text("Refunded", style = MaterialTheme.typography.bodyMedium)
            DisplayStatus.NONE -> Unit
        }
        if (t.status == DisplayStatus.PURCHASED) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = onActivate, enabled = !busy) { Text("Activate") }
                OutlinedButton(onClick = onRefund, enabled = !busy && refundOpen) { Text("Refund") }
            }
            DisabledReason(
                busy,
                when {
                    t.settled -> "Refund not possible: the ticket was settled."
                    !refundOpen -> "Refund not possible: the refund period ended."
                    else -> null
                },
            )
        }
    }
}
