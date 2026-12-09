package lt.vu.transitticket.ui.app

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AdminPanelSettings
import androidx.compose.material.icons.outlined.ConfirmationNumber
import androidx.compose.material.icons.outlined.QrCode2
import androidx.compose.material.icons.outlined.QrCodeScanner
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.adaptive.currentWindowAdaptiveInfoV2
import androidx.compose.material3.adaptive.navigationsuite.NavigationSuiteScaffold
import androidx.compose.material3.adaptive.navigationsuite.NavigationSuiteScaffoldDefaults
import androidx.compose.material3.adaptive.navigationsuite.NavigationSuiteType
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import lt.vu.transitticket.appViewModel
import lt.vu.transitticket.chain.Role
import lt.vu.transitticket.ui.components.ConnectPrompt
import lt.vu.transitticket.ui.components.NetworkHeader
import lt.vu.transitticket.ui.components.TxStatusBar
import lt.vu.transitticket.ui.components.WrongNetworkPrompt
import lt.vu.transitticket.ui.inspector.InspectScreen
import lt.vu.transitticket.ui.operator.FundsScreen
import lt.vu.transitticket.ui.operator.StaffScreen
import lt.vu.transitticket.ui.operator.TicketTypesScreen
import lt.vu.transitticket.ui.passenger.BuyScreen
import lt.vu.transitticket.ui.passenger.FinesScreen
import lt.vu.transitticket.ui.passenger.MyQrSheet
import lt.vu.transitticket.ui.passenger.TicketsScreen

enum class Area(val label: String, val icon: ImageVector) {
    PASSENGER("Passenger", Icons.Outlined.ConfirmationNumber),
    INSPECT("Inspect", Icons.Outlined.QrCodeScanner),
    OPERATOR("Operator", Icons.Outlined.AdminPanelSettings),
}

fun Role.areas(): List<Area> = when (this) {
    Role.OPERATOR -> listOf(Area.PASSENGER, Area.OPERATOR)
    Role.INSPECTOR -> listOf(Area.PASSENGER, Area.INSPECT)
    Role.PASSENGER -> listOf(Area.PASSENGER)
}

/** Bottom bar on phones, side rail on tablets; hidden when the account has only the Passenger area. */
@Composable
fun AppScaffold(onConnect: () -> Unit, onSwitchNetwork: () -> Unit) {
    val vm = appViewModel { AppViewModel(it) }
    val ui by vm.state.collectAsStateWithLifecycle()
    val tx by vm.tx.collectAsStateWithLifecycle()
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { vm.onResume() }

    val areas = ui.role.areas()
    var current by rememberSaveable { mutableStateOf(Area.PASSENGER) }
    if (current !in areas) current = Area.PASSENGER   // role lost after an account switch

    NavigationSuiteScaffold(
        layoutType = if (areas.size > 1) NavigationSuiteScaffoldDefaults.calculateFromAdaptiveInfo(currentWindowAdaptiveInfoV2())
        else NavigationSuiteType.None,
        navigationSuiteItems = {
            areas.forEach { area ->
                item(
                    selected = area == current,
                    onClick = { current = area },
                    icon = { Icon(area.icon, contentDescription = null) },
                    label = { Text(area.label) },
                )
            }
        },
    ) {
        Column(Modifier.fillMaxSize().safeDrawingPadding()) {
            NetworkHeader(ui, onSwitchNetwork, onDisconnect = vm::disconnect)
            Box(Modifier.weight(1f)) {
                val account = ui.account
                when {
                    account == null -> ConnectPrompt(onConnect)
                    ui.wrongNetwork -> WrongNetworkPrompt(onSwitchNetwork)
                    else -> when (current) {
                        Area.PASSENGER -> PassengerArea(account.address)
                        Area.INSPECT -> InspectScreen(account.address)
                        Area.OPERATOR -> OperatorArea(account.address)
                    }
                }
            }
            TxStatusBar(tx, onOpenMetaMask = vm::openMetaMask, onDismiss = vm::dismissTx)
        }
    }
}

@Composable
private fun Tabs(
    titles: List<String>,
    initial: Int = 0,
    action: @Composable () -> Unit = {},
    content: @Composable (tab: Int, select: (Int) -> Unit) -> Unit,
) {
    var tab by rememberSaveable { mutableIntStateOf(initial) }
    Column {
        Row(verticalAlignment = Alignment.CenterVertically) {
            PrimaryTabRow(selectedTabIndex = tab, modifier = Modifier.weight(1f)) {
                titles.forEachIndexed { i, title -> Tab(selected = tab == i, onClick = { tab = i }, text = { Text(title) }) }
            }
            action()
        }
        content(tab) { tab = it }
    }
}

@Composable
fun PassengerArea(account: String) {
    var showQr by rememberSaveable { mutableStateOf(false) }
    Tabs(
        listOf("Buy", "My tickets", "Fines"),
        initial = 1,
        action = { IconButton(onClick = { showQr = true }) { Icon(Icons.Outlined.QrCode2, contentDescription = "Show my QR code") } },
    ) { tab, select ->
        when (tab) {
            0 -> BuyScreen(account, onBought = { select(1) })
            1 -> TicketsScreen(account)
            2 -> FinesScreen(account)
        }
    }
    if (showQr) MyQrSheet(account, onDismiss = { showQr = false })
}

@Composable
fun OperatorArea(account: String) = Tabs(listOf("Ticket types", "Staff & fines", "Funds")) { tab, _ ->
    when (tab) {
        0 -> TicketTypesScreen(account)
        1 -> StaffScreen(account)
        2 -> FundsScreen(account)
    }
}
