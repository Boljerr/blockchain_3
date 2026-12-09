package lt.vu.transitticket

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewmodel.compose.viewModel
import com.reown.appkit.client.AppKit
import lt.vu.transitticket.chain.ContractReader
import lt.vu.transitticket.config.DeploymentLoader
import lt.vu.transitticket.wallet.TxRunner
import lt.vu.transitticket.wallet.WalletSession
import org.web3j.protocol.Web3j
import org.web3j.protocol.http.HttpService

class AppContainer(context: Context) {
    val deployment = DeploymentLoader.load(context)
    val web3: Web3j = Web3j.build(HttpService(BuildConfig.RPC_URL))
    val reader = ContractReader(web3, deployment)
    val wallet = WalletSession(context.applicationContext).also { AppKit.setDelegate(it) }
    val txRunner = TxRunner(reader, wallet)
}

/** ViewModel with access to the container: val vm = appViewModel { TicketsViewModel(it) } */
@Composable
inline fun <reified VM : ViewModel> appViewModel(crossinline create: (AppContainer) -> VM): VM {
    val container = (LocalContext.current.applicationContext as TransitApp).container
    return viewModel { create(container) }
}
