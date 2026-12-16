package lt.vu.transitticket.ui.app

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import lt.vu.transitticket.AppContainer
import lt.vu.transitticket.chain.Role
import lt.vu.transitticket.wallet.TxState
import lt.vu.transitticket.wallet.WalletSession
import java.math.BigInteger

data class AppUiState(
    val account: WalletSession.Account? = null,
    val role: Role = Role.PASSENGER,
    val balanceWei: BigInteger? = null,
    val wrongNetwork: Boolean = false,
    val relayOk: Boolean = true,
)

class AppViewModel(private val c: AppContainer) : ViewModel() {
    private val _state = MutableStateFlow(AppUiState())
    val state = _state.asStateFlow()
    val tx = c.txRunner.state
    private val rereads = MutableStateFlow(0)

    init {
        viewModelScope.launch { combine(c.wallet.account, rereads) { a, _ -> a }.collectLatest { onAccount(it) } }
        // A reverted transaction costs gas too, so the balance is re-read after a failure as well.
        viewModelScope.launch { tx.collect { if (it is TxState.Confirmed || it is TxState.Failed) reread() } }
        viewModelScope.launch { c.wallet.relayAvailable.collect { ok -> _state.update { it.copy(relayOk = ok) } } }
    }

    /** Runs on account changes, on resume and after transactions. While the node is unreachable, the same account keeps its role. */
    private suspend fun onAccount(a: WalletSession.Account?) {
        val lastRole = _state.value.takeIf { it.account?.address == a?.address }?.role ?: Role.PASSENGER
        val wrongNetwork = a != null && a.chainId != c.wallet.expectedChainId
        val role = if (a == null) Role.PASSENGER else runCatching { c.reader.role(a.address) }.getOrDefault(lastRole)
        val balance = if (a == null || wrongNetwork) null else runCatching { c.reader.balance(a.address) }.getOrNull()
        currentCoroutineContext().ensureActive()   // runCatching also swallows cancellation; don't publish an outdated account
        _state.update { it.copy(account = a, role = role, balanceWei = balance, wrongNetwork = wrongNetwork) }
    }

    private fun reread() = rereads.update { it + 1 }
    fun onResume() { c.wallet.refresh(); reread() }
    fun disconnect() = c.wallet.disconnect()
    fun dismissTx() = c.txRunner.dismiss()
    fun openMetaMask() = c.wallet.openMetaMask()
}
