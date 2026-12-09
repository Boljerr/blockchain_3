package lt.vu.transitticket.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import lt.vu.transitticket.BuildConfig
import lt.vu.transitticket.util.shortAddress
import lt.vu.transitticket.wallet.TxState
import lt.vu.transitticket.wallet.isBusy

/** The one bar for the shared transaction state, above the bottom navigation. */
@Composable
fun TxStatusBar(tx: TxState, onOpenMetaMask: () -> Unit, onDismiss: () -> Unit) {
    val (text, detail) = when (tx) {
        TxState.Idle -> return
        is TxState.Checking -> "Checking with the contract…" to tx.label
        is TxState.AwaitingWallet -> "Confirm ‘${tx.label}’ in MetaMask" to null
        is TxState.Pending -> "Waiting for confirmation…" to "${tx.label} · ${tx.hash.shortAddress()}"
        is TxState.Confirmed -> "Done: ${tx.label}" to "Gas used ${tx.gasUsed} · ${tx.hash.shortAddress()}"
        is TxState.Failed -> tx.message to tx.label
    }
    val colors = MaterialTheme.colorScheme
    val failed = tx is TxState.Failed
    Surface(
        color = if (failed) colors.errorContainer else colors.secondaryContainer,
        contentColor = if (failed) colors.onErrorContainer else colors.onSecondaryContainer,
        modifier = Modifier.fillMaxWidth().semantics { liveRegion = LiveRegionMode.Polite },
    ) {
        Row(
            Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (tx.isBusy) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
            Column(Modifier.weight(1f)) {
                Text(text, style = MaterialTheme.typography.bodyMedium)
                detail?.let { Text(it, style = MaterialTheme.typography.labelMedium) }
            }
            when (tx) {
                is TxState.AwaitingWallet -> TextButton(onClick = onOpenMetaMask) { Text("Open MetaMask") }
                is TxState.Confirmed -> {
                    if (BuildConfig.EXPLORER_URL.isNotEmpty()) {
                        val uriHandler = LocalUriHandler.current
                        TextButton(onClick = { uriHandler.openUri("${BuildConfig.EXPLORER_URL}/tx/${tx.hash}") }) { Text("Etherscan") }
                    }
                    TextButton(onClick = onDismiss) { Text("Dismiss") }
                }
                is TxState.Failed -> TextButton(onClick = onDismiss) { Text("Dismiss") }
                else -> Unit
            }
        }
    }
}
