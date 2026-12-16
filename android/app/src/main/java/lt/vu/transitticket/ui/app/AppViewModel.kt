package lt.vu.transitticket.ui.app

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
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
    private val rereads = MutableStateFlow(0)

    init {
        viewModelScope.launch { combine(c.wallet.account, rereads) { a, _ -> a }.collectLatest { onAccount(it) } }
        viewModelScope.launch { c.wallet.relayAvailable.collect { ok -> _state.update { it.copy(relayOk = ok) } } }
        viewModelScope.launch {
            while (isActive) {
                val ok = runCatching { c.reader.nodeChainId() == BuildConfig.CHAIN_ID }.getOrDefault(false)
                _state.update { it.copy(nodeOk = ok) }
                delay(10_000)
            }
        }
    }

    /** Runs on account changes and on resume. While the node is unreachable, the same account keeps its role. */
    private suspend fun onAccount(a: WalletSession.Account?) {
        val lastRole = _state.value.takeIf { it.account?.address == a?.address }?.role ?: Role.PASSENGER
        val wrongNetwork = a != null && a.chainId != c.wallet.expectedChainId
        val role = if (a == null) Role.PASSENGER else runCatching { c.reader.role(a.address) }.getOrDefault(lastRole)
        currentCoroutineContext().ensureActive()   // runCatching also swallows cancellation; don't publish an outdated account
        _state.update { it.copy(account = a, role = role, wrongNetwork = wrongNetwork) }
    }

    private fun reread() = rereads.update { it + 1 }
    fun onResume() { c.wallet.refresh(); reread() }
    fun disconnect() = c.wallet.disconnect()
    fun dismissTx() = c.txRunner.dismiss()
    fun openMetaMask() = c.wallet.openMetaMask()
}
