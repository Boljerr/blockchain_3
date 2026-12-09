package lt.vu.transitticket.ui.app

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import lt.vu.transitticket.AppContainer
import lt.vu.transitticket.BuildConfig
import lt.vu.transitticket.chain.Role
import lt.vu.transitticket.wallet.WalletSession

data class AppUiState(
    val account: WalletSession.Account? = null,
    val role: Role = Role.PASSENGER,
    val wrongNetwork: Boolean = false,
    val nodeOk: Boolean = true,
    val relayOk: Boolean = true,
)

class AppViewModel(private val c: AppContainer) : ViewModel() {
    private val _state = MutableStateFlow(AppUiState())
    val state = _state.asStateFlow()
    val tx = c.txRunner.state

    init {
        viewModelScope.launch { c.wallet.account.collect { onAccount(it) } }
        viewModelScope.launch { c.wallet.relayAvailable.collect { ok -> _state.update { it.copy(relayOk = ok) } } }
        viewModelScope.launch {
            while (isActive) {
                val ok = runCatching { c.reader.nodeChainId() == BuildConfig.CHAIN_ID }.getOrDefault(false)
                _state.update { it.copy(nodeOk = ok) }
                delay(10_000)
            }
        }
    }

    /** Role is re-read on every account change, so switching accounts in MetaMask changes the tabs. */
    private suspend fun onAccount(a: WalletSession.Account?) {
        val role = a?.let { runCatching { c.reader.role(it.address) }.getOrDefault(Role.PASSENGER) } ?: Role.PASSENGER
        _state.update { it.copy(account = a, role = role, wrongNetwork = a != null && a.chainId != c.wallet.expectedChainId) }
    }

    fun onResume() = c.wallet.refresh()
    fun disconnect() = c.wallet.disconnect()
    fun dismissTx() = c.txRunner.dismiss()
    fun openMetaMask() = c.wallet.openMetaMask()
}
