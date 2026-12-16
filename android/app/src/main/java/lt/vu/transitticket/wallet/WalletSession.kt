package lt.vu.transitticket.wallet

import android.content.Context
import android.content.Intent
import android.util.Log
import com.reown.appkit.client.AppKit
import com.reown.appkit.client.Modal
import com.reown.appkit.client.models.request.Request
import com.reown.appkit.client.models.request.SentRequestResult
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withTimeout
import lt.vu.transitticket.BuildConfig
import lt.vu.transitticket.TAG
import lt.vu.transitticket.util.isAddress
import org.json.JSONArray
import org.json.JSONObject
import java.math.BigInteger
import kotlin.time.Duration.Companion.minutes

/** The only AppKit delegate: exposes the connected account and turns wallet answers into a suspend call. */
class WalletSession(private val appContext: Context) : AppKit.ModalDelegate {

    data class Account(val address: String, val chainId: String)   // chainId like "eip155:31337"

    class WalletRejected : Exception("Cancelled in MetaMask. Nothing was sent.")
    class WalletFailed(message: String) : Exception(message)

    val expectedChainId = "eip155:${BuildConfig.CHAIN_ID}"

    private val _account = MutableStateFlow<Account?>(null)
    val account = _account.asStateFlow()
    private val _relayAvailable = MutableStateFlow(true)
    val relayAvailable = _relayAvailable.asStateFlow()

    @Volatile private var pending: CompletableDeferred<String>? = null

    /** Set to false if the spike showed that AppKit already opens MetaMask by itself. */
    var openWalletAfterRequest = true

    init { refresh() }

    /** Re-read the session. Called on every resume and on every session callback. */
    fun refresh() {
        val a = runCatching { AppKit.getAccount() }.getOrNull()
        _account.value = a?.let { accountOrNull(it.address, it.chain.id) }
    }

    fun disconnect() = AppKit.disconnect(onSuccess = { _account.value = null }, onError = { Log.e(TAG, "disconnect", it) })

    /** Sends eth_sendTransaction to MetaMask and returns the transaction hash. */
    suspend fun sendTransaction(from: String, to: String, data: String, valueWei: BigInteger): String {
        check(pending == null) { "Another wallet request is still open" }
        val deferred = CompletableDeferred<String>().also { pending = it }
        val tx = JSONObject().put("from", from).put("to", to).put("data", data).put("value", "0x" + valueWei.toString(16))
        AppKit.request(
            Request(method = "eth_sendTransaction", params = JSONArray().put(tx).toString()),
            onSuccess = { _: SentRequestResult -> if (openWalletAfterRequest) openMetaMask() },
            onError = { deferred.completeExceptionally(WalletFailed(it.message ?: "Could not reach MetaMask.")) },
        )
        return try { withTimeout(5.minutes) { deferred.await() } } finally { pending = null }
    }

    fun openMetaMask() {
        appContext.packageManager.getLaunchIntentForPackage("io.metamask")
            ?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            ?.let(appContext::startActivity)
    }

    // ---- AppKit callbacks: arrive on a background thread ----
    override fun onSessionRequestResponse(response: Modal.Model.SessionRequestResponse) {
        val deferred = pending ?: return
        when (val r = response.result) {
            is Modal.Model.JsonRpcResponse.JsonRpcResult -> deferred.complete(r.result.toString())
            is Modal.Model.JsonRpcResponse.JsonRpcError -> deferred.completeExceptionally(
                // Use the code you recorded in the spike; 4001 and 5000 are the usual "user rejected" codes
                if (r.code in setOf(4001, 5000) || r.message.contains("reject", ignoreCase = true)) WalletRejected()
                else WalletFailed("MetaMask error ${r.code}: ${r.message}")
            )
        }
    }
    override fun onRequestExpired(request: Modal.Model.ExpiredRequest) {
        pending?.completeExceptionally(WalletFailed("The request expired in MetaMask. Try again."))
    }
    override fun onSessionApproved(approvedSession: Modal.Model.ApprovedSession) = refresh()
    override fun onSessionUpdate(updatedSession: Modal.Model.UpdatedSession) = refresh()
    override fun onSessionEvent(sessionEvent: Modal.Model.Event) = refresh()
    @Deprecated("AppKit's old event callback; the new one above handles events")
    override fun onSessionEvent(sessionEvent: Modal.Model.SessionEvent) = Unit
    override fun onSessionDelete(deletedSession: Modal.Model.DeletedSession) { _account.value = null }
    override fun onSessionRejected(rejectedSession: Modal.Model.RejectedSession) { Log.w(TAG, "session rejected $rejectedSession") }
    override fun onSessionExtend(session: Modal.Model.Session) = Unit
    override fun onProposalExpired(proposal: Modal.Model.ExpiredProposal) = Unit
    override fun onConnectionStateChange(state: Modal.Model.ConnectionState) { _relayAvailable.value = state.isAvailable }
    override fun onError(error: Modal.Model.Error) { Log.e(TAG, "AppKit", error.throwable) }
}

/** AppKit returns "" when the session has no account on the selected chain; that is not a usable connection. */
internal fun accountOrNull(address: String, chainId: String): WalletSession.Account? =
    if (isAddress(address)) WalletSession.Account(address, chainId) else null
