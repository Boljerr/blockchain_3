package lt.vu.transitticket.chain

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import lt.vu.transitticket.config.Deployment
import org.web3j.abi.EventEncoder
import org.web3j.abi.FunctionEncoder
import org.web3j.abi.FunctionReturnDecoder
import org.web3j.abi.TypeReference
import org.web3j.abi.datatypes.Address
import org.web3j.abi.datatypes.Bool
import org.web3j.abi.datatypes.DynamicArray
import org.web3j.abi.datatypes.Event
import org.web3j.abi.datatypes.Function
import org.web3j.abi.datatypes.Type
import org.web3j.abi.datatypes.Utf8String
import org.web3j.abi.datatypes.generated.Uint256
import org.web3j.abi.datatypes.generated.Uint32
import org.web3j.abi.datatypes.generated.Uint64
import org.web3j.abi.datatypes.generated.Uint8
import org.web3j.protocol.Web3j
import org.web3j.protocol.core.DefaultBlockParameter
import org.web3j.protocol.core.DefaultBlockParameterName.LATEST
import org.web3j.protocol.core.methods.request.EthFilter
import org.web3j.protocol.core.methods.request.Transaction
import org.web3j.protocol.core.methods.response.Log
import org.web3j.protocol.core.methods.response.TransactionReceipt
import java.math.BigInteger

class ContractReader(private val web3: Web3j, private val deployment: Deployment) {
    val contract: String = deployment.address

    /** The contract would reject the call; [userMessage] is ready to show. */
    class Reverted(val userMessage: String) : Exception(userMessage)

    private suspend fun call(fn: Function, from: String = ZERO): List<Type<*>> = withContext(Dispatchers.IO) {
        val tx = Transaction.createEthCallTransaction(from, contract, FunctionEncoder.encode(fn))
        val response = web3.ethCall(tx, LATEST).send()
        if (response.hasError()) throw Reverted(ContractErrors.decode(response.error.data ?: response.error.message))
        // An address with no code answers every call with "0x"; without this the first field access fails with "Index: 0".
        if (response.value.removePrefix("0x").isEmpty()) throw Reverted("No contract at $contract on this node. Run the deploy script, then pull to refresh.")
        FunctionReturnDecoder.decode(response.value, fn.outputParameters)
    }

    /** Runs a write as eth_call from the user's address. Throws Reverted with the decoded reason. */
    suspend fun simulate(from: String, data: String, valueWei: BigInteger) = withContext(Dispatchers.IO) {
        val tx = Transaction(from, null, null, null, contract, valueWei, data)
        val response = web3.ethCall(tx, LATEST).send()
        if (response.hasError()) throw Reverted(ContractErrors.decode(response.error.data ?: response.error.message))
    }

    private fun List<Type<*>>.uint(i: Int) = (this[i] as Uint256).value
    private fun List<Type<*>>.u64(i: Int) = (this[i] as Uint64).value.toLong()
    private fun List<Type<*>>.u8(i: Int) = (this[i] as Uint8).value.toInt()
    private fun List<Type<*>>.addr(i: Int) = (this[i] as Address).value
    private fun List<Type<*>>.bool(i: Int) = (this[i] as Bool).value
    @Suppress("UNCHECKED_CAST")
    private fun List<Type<*>>.ids() = (this[0] as DynamicArray<Uint256>).value.map { it.value }

    // ---- roles and settings ----
    suspend fun operator(): String = call(Abi.operator()).addr(0)
    suspend fun isInspector(a: String): Boolean = call(Abi.isInspector(a)).bool(0)
    suspend fun role(a: String): Role = when {
        operator().equals(a, ignoreCase = true) -> Role.OPERATOR
        isInspector(a) -> Role.INSPECTOR
        else -> Role.PASSENGER
    }

    suspend fun funds() = Funds(
        earnedWei = call(Abi.earnedWei()).uint(0),
        refundableWei = call(Abi.refundableWei()).uint(0),
        balanceWei = withContext(Dispatchers.IO) { web3.ethGetBalance(contract, LATEST).send().balance },
        fineAmountWei = call(Abi.fineAmountWei()).uint(0),
        refundWindowSeconds = (call(Abi.refundWindow())[0] as Uint32).value.toLong(),
    )

    // ---- ticket types ----
    suspend fun ticketTypes(): List<TicketType> {
        val count = call(Abi.ticketTypeCount()).uint(0).toInt()
        return (0 until count).map { i ->
            val id = BigInteger.valueOf(i.toLong())
            val r = call(Abi.getTicketType(id))
            TicketType(id, (r[0] as Utf8String).value, r.uint(1), (r[2] as Uint32).value.toLong(), r.bool(3))
        }
    }

    // ---- tickets ----
    suspend fun ticket(id: BigInteger): Ticket {
        val r = call(Abi.getTicket(id))
        val display = DisplayStatus.entries[call(Abi.displayStatus(id)).u8(0)]
        return Ticket(id, r.uint(0), r.addr(1), r.uint(2), r.u64(3), r.u64(4), r.u64(5), r.bool(7), display)
    }
    suspend fun ticketsOf(a: String): List<Ticket> = call(Abi.ticketsOf(a)).ids().map { ticket(it) }.sortedByDescending { it.id }
    suspend fun allTickets(): List<Ticket> {
        val count = call(Abi.ticketCount()).uint(0).toLong()
        return (0 until count).map { ticket(BigInteger.valueOf(it)) }.sortedByDescending { it.id }
    }
    suspend fun hasValidTicket(a: String): Boolean = call(Abi.hasValidTicket(a)).bool(0)
    suspend fun validUntil(a: String): Long = call(Abi.validUntil(a)).u64(0)

    // ---- fines ----
    suspend fun fine(id: BigInteger): Fine {
        val r = call(Abi.getFine(id))
        return Fine(id, r.addr(0), r.addr(1), r.uint(2), r.u64(3), FineStatus.entries[r.u8(4)])
    }
    suspend fun finesOf(a: String): List<Fine> = call(Abi.finesOf(a)).ids().map { fine(it) }.sortedByDescending { it.id }
    suspend fun allFines(): List<Fine> {
        val count = call(Abi.fineCount()).uint(0).toLong()
        return (0 until count).map { fine(BigInteger.valueOf(it)) }.sortedByDescending { it.id }
    }

    // ---- inspectors, rebuilt from events ----
    private val inspectorAdded = Event("InspectorAdded", listOf(object : TypeReference<Address>(true) {}))
    private val inspectorRemoved = Event("InspectorRemoved", listOf(object : TypeReference<Address>(true) {}))

    suspend fun inspectors(): List<String> = withContext(Dispatchers.IO) {
        val added = EventEncoder.encode(inspectorAdded)
        val filter = EthFilter(DefaultBlockParameter.valueOf(BigInteger.valueOf(deployment.deployBlock)), LATEST, contract)
            .addOptionalTopics(added, EventEncoder.encode(inspectorRemoved))
        val logs = web3.ethGetLogs(filter).send().logs.map { it.get() as Log }
        val current = linkedSetOf<String>()
        logs.sortedWith(compareBy({ it.blockNumber }, { it.logIndex })).forEach { log ->
            val address = "0x" + log.topics[1].takeLast(40)
            if (log.topics[0] == added) current += address.lowercase() else current -= address.lowercase()
        }
        current.toList()
    }

    // ---- chain state ----
    /** Latest block time in seconds. Use this, not the phone clock, for countdowns. */
    suspend fun chainNow(): Long = withContext(Dispatchers.IO) {
        web3.ethGetBlockByNumber(LATEST, false).send().block.timestamp.toLong()
    }
    suspend fun nodeChainId(): Long = withContext(Dispatchers.IO) { web3.ethChainId().send().chainId.toLong() }
    suspend fun receipt(hash: String): TransactionReceipt? = withContext(Dispatchers.IO) {
        web3.ethGetTransactionReceipt(hash).send().transactionReceipt.orElse(null)
    }

    companion object { const val ZERO = "0x0000000000000000000000000000000000000000" }
}
