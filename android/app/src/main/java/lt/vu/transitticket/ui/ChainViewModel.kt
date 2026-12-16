package lt.vu.transitticket.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import lt.vu.transitticket.AppContainer
import lt.vu.transitticket.chain.ContractReader
import lt.vu.transitticket.wallet.isBusy
import org.web3j.abi.datatypes.Function
import java.io.IOException
import java.math.BigInteger

data class Ui<T>(val loading: Boolean = true, val error: String? = null, val data: T? = null)

abstract class ChainViewModel<T>(protected val c: AppContainer) : ViewModel() {
    private val _ui = MutableStateFlow(Ui<T>())
    val ui = _ui.asStateFlow()
    val busy = c.txRunner.state.map { it.isBusy }.stateIn(viewModelScope, SharingStarted.Eagerly, false)
    protected var account = ""
        private set
    private var loadJob: Job? = null

    protected abstract suspend fun fetch(account: String): T

    fun load(account: String) {
        if (account != this.account) _ui.value = Ui()
        this.account = account
        loadJob?.cancel()
        loadJob = viewModelScope.launch {
            _ui.update { it.copy(loading = true, error = null) }
            try {
                _ui.value = Ui(loading = false, data = fetch(account))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _ui.update { it.copy(loading = false, error = errorText(e)) }
            }
        }
    }

    fun reload() = load(account)

    protected fun act(label: String, fn: Function, valueWei: BigInteger = BigInteger.ZERO, onConfirmed: () -> Unit = {}) {
        viewModelScope.launch {
            if (c.txRunner.run(label, fn, valueWei)) onConfirmed()
            reload()
        }
    }
}

fun errorText(e: Exception): String = when (e) {
    is ContractReader.Reverted -> e.userMessage
    is IOException -> "Can't reach the node. Is it running?"
    else -> "Could not load. ${e.message.orEmpty()}"
}
