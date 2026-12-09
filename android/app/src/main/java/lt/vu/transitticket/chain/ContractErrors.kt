package lt.vu.transitticket.chain

import lt.vu.transitticket.util.toEth
import org.web3j.abi.FunctionReturnDecoder
import org.web3j.abi.TypeReference
import org.web3j.abi.Utils
import org.web3j.abi.datatypes.Type
import org.web3j.abi.datatypes.Utf8String
import org.web3j.abi.datatypes.generated.Uint256
import org.web3j.abi.datatypes.generated.Uint8
import org.web3j.crypto.Hash
import java.math.BigInteger

/** Custom error selector (first 4 bytes of keccak256 of the signature) → the spec's user message. */
object ContractErrors {
    private class Spec(
        val signature: String,
        val params: List<TypeReference<*>> = emptyList(),
        val message: (List<Type<*>>) -> String,
    )

    private fun BigInteger.ticketStatus() = TicketStatus.entries.getOrNull(toInt())?.name?.lowercase() ?: "in another state"
    private fun BigInteger.fineStatus() = FineStatus.entries.getOrNull(toInt())?.name?.lowercase() ?: "in another state"
    private fun List<Type<*>>.uint(i: Int) = (this[i] as Uint256).value
    private fun List<Type<*>>.u8(i: Int) = (this[i] as Uint8).value

    private val specs = listOf(
        Spec("NotOperator()") { "Only the operator can do this." },
        Spec("NotInspector()") { "Only a registered inspector can do this." },
        Spec("NotTicketOwner()") { "This ticket belongs to another account." },
        Spec("NotFinedPassenger()") { "This fine was issued to another account." },
        Spec("UnknownTicketType()") { "This ticket type does not exist." },
        Spec("TicketTypeInactive()") { "This ticket type is not on sale." },
        Spec("WrongPayment(uint256,uint256)", listOf(out<Uint256>(), out<Uint256>())) {
            "Wrong amount: expected ${it.uint(0).toEth()} ETH, sent ${it.uint(1).toEth()} ETH."
        },
        Spec("WrongTicketStatus(uint8)", listOf(out<Uint8>())) { "Not possible: this ticket is ${it.u8(0).ticketStatus()}." },
        Spec("RefundWindowClosed()") { "The refund period for this ticket has ended." },
        Spec("RefundWindowOpen()") { "This ticket can still be refunded. Settle it after the refund period." },
        Spec("AlreadySettled()") { "This ticket was already settled." },
        Spec("PassengerHasValidTicket()") { "This passenger has a valid ticket. No fine was issued." },
        Spec("WrongFineStatus(uint8)", listOf(out<Uint8>())) { "This fine is already ${it.u8(0).fineStatus()}." },
        Spec("InsufficientEarnings(uint256)", listOf(out<Uint256>())) {
            "Only ${it.uint(0).toEth()} ETH is available to withdraw."
        },
        Spec("InvalidInput()") { "Check the values you entered." },
        Spec("TransferFailed()") { "The ETH transfer failed. Nothing was changed." },
        // OpenZeppelin's name differs by version: check the compiled ABI (the unit test does)
        Spec("ReentrancyGuardReentrantCall()") { "Blocked a repeated call." },
        // Solidity's built-ins, in case a require("...") or a panic slips in
        Spec("Error(string)", listOf(out<Utf8String>())) { (it[0] as Utf8String).value },
        Spec("Panic(uint256)", listOf(out<Uint256>())) { "The contract hit an internal error (panic ${it.uint(0)})." },
    )

    fun selector(signature: String): String = Hash.sha3String(signature).substring(0, 10)
    private val bySelector = specs.associateBy { selector(it.signature) }
    val knownSignatures: List<String> get() = specs.map { it.signature }

    /** [raw] = the error's data field, or the call result, or the error message if nothing else. */
    fun decode(raw: String?): String {
        val hex = raw?.let { Regex("0x[0-9a-fA-F]{8,}").find(it)?.value }
            ?: return "The contract rejected this action."
        val spec = bySelector[hex.substring(0, 10).lowercase()]
            ?: return "The contract rejected this action (error ${hex.take(10)})."
        // Truncated or malformed parameters must not crash the app: fall back to the bare error name
        return runCatching {
            val args: List<Type<*>> = if (spec.params.isEmpty()) emptyList()
            else FunctionReturnDecoder.decode("0x" + hex.substring(10), Utils.convert(spec.params))
            spec.message(args)
        }.getOrElse { "The contract rejected this action (${spec.signature.substringBefore('(')})." }
    }
}
