package lt.vu.transitticket

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.material.navigation.ModalBottomSheetLayout
import androidx.compose.material.navigation.rememberBottomSheetNavigator
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import com.reown.appkit.ui.appKitGraph
import com.reown.appkit.ui.openAppKit
import lt.vu.transitticket.ui.app.AppScaffold
import lt.vu.transitticket.ui.theme.TransitTicketTheme

/** AppKit's connect sheet needs a bottom-sheet navigator at the root; the app's own navigation lives in "app". */
class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            TransitTicketTheme {
                val sheetNavigator = rememberBottomSheetNavigator()
                val rootNav = rememberNavController(sheetNavigator)
                ModalBottomSheetLayout(bottomSheetNavigator = sheetNavigator) {
                    NavHost(navController = rootNav, startDestination = "app") {
                        composable("app") {
                            AppScaffold(
                                onConnect = { rootNav.openAppKit(shouldOpenChooseNetwork = false) },
                                onSwitchNetwork = { rootNav.openAppKit(shouldOpenChooseNetwork = true) },
                            )
                        }
                        appKitGraph(rootNav)
                    }
                }
            }
        }
    }
}
