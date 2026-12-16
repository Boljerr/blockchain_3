package lt.vu.transitticket.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AccountBalanceWallet
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.SwapHoriz
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import lt.vu.transitticket.BuildConfig
import lt.vu.transitticket.ui.app.AppUiState

/** Account, balance and role above the network; below them at most one banner, most urgent first. */
@Composable
fun NetworkHeader(ui: AppUiState, onSwitchNetwork: () -> Unit, onDisconnect: () -> Unit) = Column {
    Row(
        Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        val account = ui.account
        Column(Modifier.weight(1f)) {
            if (account != null) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), itemVerticalAlignment = Alignment.CenterVertically) {
                    AddressText(account.address, style = MaterialTheme.typography.titleSmall)
                    ui.balanceWei?.let { EthText(it, style = MaterialTheme.typography.titleSmall, decimals = 4) }
                    RoleChip(ui.role)
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                val (status, color) = when {
                    account == null -> "Not connected" to MaterialTheme.colorScheme.outline
                    ui.wrongNetwork -> "Wrong network" to MaterialTheme.colorScheme.error
                    else -> "Connected" to MaterialTheme.colorScheme.primary
                }
                Box(Modifier.size(8.dp).background(color, CircleShape))
                Text(
                    "  ${BuildConfig.CHAIN_NAME} (${BuildConfig.CHAIN_ID}) · $status",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        if (account != null) {
            var menu by remember { mutableStateOf(false) }
            Box {
                IconButton(onClick = { menu = true }) { Icon(Icons.Outlined.MoreVert, contentDescription = "More options") }
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    DropdownMenuItem(text = { Text("Disconnect") }, onClick = { menu = false; onDisconnect() })
                }
            }
        }
    }
    val banner = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)
    when {
        // AppKit reports the relay as down while idle with no session, so only warn once a wallet is connected.
        ui.account != null && !ui.relayOk -> ErrorBanner("No connection to the WalletConnect relay. Check the internet connection.", modifier = banner)
        ui.wrongNetwork -> ErrorBanner("MetaMask is on another network.", "Switch network", onSwitchNetwork, banner)
    }
    HorizontalDivider()
}

@Composable
fun ConnectPrompt(onConnect: () -> Unit) =
    CenteredPrompt(Icons.Outlined.AccountBalanceWallet, "Connect MetaMask to buy and use tickets.", "Connect MetaMask", onConnect)

@Composable
fun WrongNetworkPrompt(onSwitchNetwork: () -> Unit) = CenteredPrompt(
    Icons.Outlined.SwapHoriz,
    "MetaMask is on another network. This app uses ${BuildConfig.CHAIN_NAME} (${BuildConfig.CHAIN_ID}).",
    "Switch network",
    onSwitchNetwork,
)
