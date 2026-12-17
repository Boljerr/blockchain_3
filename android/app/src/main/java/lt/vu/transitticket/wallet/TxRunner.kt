package lt.vu.transitticket.wallet

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import lt.vu.transitticket.BuildConfig
import lt.vu.transitticket.chain.ContractReader
import org.web3j.abi.FunctionEncoder
import org.web3j.abi.datatypes.Function
import java.io.IOException
import java.math.BigInteger

sealed interface TxState {
    data object Idle : TxState
    data class Checking(val label: String) : TxState
    data class AwaitingWallet(val label: String) : TxState
    data class Pending(val label: String, val hash: String) : TxState
    data class Confirmed(val label: String, val hash: String, val gasUsed: BigInteger) : TxState
    data class Failed(val label: String, val message: String) : TxState
}

val TxState.isBusy get() = this is TxState.Checking || this is TxState.AwaitingWallet || this is TxState.Pending

class TxRunner(private val reader: ContractReader, private val wallet: WalletSession) {
    private val _state = MutableStateFlow<TxState>(TxState.Idle)
    val state = _state.asStateFlow()

    suspend fun run(label: String, fn: Function, valueWei: BigInteger = BigInteger.ZERO): Boolean {
        if (_state.value.isBusy) return false
        val account = wallet.account.value ?: return fail(label, "Connect MetaMask first.")
        if (account.chainId != wallet.expectedChainId) return fail(label, "Switch MetaMask to ${BuildConfig.CHAIN_NAME} first.")
        val data = FunctionEncoder.encode(fn)

        _state.value = TxState.Checking(label)
        try {
            reader.simulate(account.address, data, valueWei)
        } catch (e: ContractReader.Reverted) {
            return fail(label, e.userMessage)
        } catch (e: IOException) {
            return fail(label, "Cannot reach the blockchain node. Is it running?")
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            return fail(label, "The blockchain node returned an error. Nothing was sent. Try again.")
        }

        _state.value = TxState.AwaitingWallet(label)
        val hash = try {
            wallet.sendTransaction(account.address, reader.contract, data, valueWei)
        } catch (e: TimeoutCancellationException) {
            return fail(label, "No answer from MetaMask after 5 minutes.")
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            return fail(label, e.message ?: "MetaMask error.")
        }

        _state.value = TxState.Pending(label, hash)
        repeat(120) {
            val receipt = runCatching { reader.receipt(hash) }.getOrNull()
            if (receipt != null) {
                return if (receipt.isStatusOK) {
                    _state.value = TxState.Confirmed(label, hash, receipt.gasUsed); true
                } else fail(label, "The transaction was included but reverted.")
            }
            delay(1_000)
        }
        return fail(label, "Still not confirmed after 2 minutes. Hash: $hash")
    }

    fun dismiss() { if (!_state.value.isBusy) _state.value = TxState.Idle }

    private fun fail(label: String, message: String): Boolean {
        _state.value = TxState.Failed(label, message)
        return false
    }
}
