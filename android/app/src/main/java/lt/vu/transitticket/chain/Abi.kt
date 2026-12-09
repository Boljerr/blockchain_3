package lt.vu.transitticket.chain

import org.web3j.abi.TypeReference
import org.web3j.abi.datatypes.Address
import org.web3j.abi.datatypes.Bool
import org.web3j.abi.datatypes.DynamicArray
import org.web3j.abi.datatypes.Function
import org.web3j.abi.datatypes.Type
import org.web3j.abi.datatypes.Utf8String
import org.web3j.abi.datatypes.generated.Uint256
import org.web3j.abi.datatypes.generated.Uint32
import org.web3j.abi.datatypes.generated.Uint64
import org.web3j.abi.datatypes.generated.Uint8
import java.math.BigInteger

inline fun <reified T : Type<*>> out(): TypeReference<*> = TypeReference.create(T::class.java)
private val uint256Array: TypeReference<*> = object : TypeReference<DynamicArray<Uint256>>() {}

object Abi {
    private fun view(name: String, inputs: List<Type<*>>, vararg outputs: TypeReference<*>) =
        Function(name, inputs, outputs.toList())
    private fun write(name: String, vararg inputs: Type<*>) = Function(name, inputs.toList(), emptyList())

    // ---- views ----
    fun operator() = view("operator", emptyList(), out<Address>())
    fun isInspector(a: String) = view("isInspector", listOf(Address(a)), out<Bool>())
    fun refundWindow() = view("refundWindow", emptyList(), out<Uint32>())
    fun fineAmountWei() = view("fineAmountWei", emptyList(), out<Uint256>())
    fun earnedWei() = view("earnedWei", emptyList(), out<Uint256>())
    fun refundableWei() = view("refundableWei", emptyList(), out<Uint256>())
    fun validUntil(a: String) = view("validUntil", listOf(Address(a)), out<Uint64>())
    fun hasValidTicket(a: String) = view("hasValidTicket", listOf(Address(a)), out<Bool>())
    fun ticketTypeCount() = view("ticketTypeCount", emptyList(), out<Uint256>())
    fun getTicketType(id: BigInteger) = view(
        "getTicketType", listOf(Uint256(id)),
        out<Utf8String>(), out<Uint256>(), out<Uint32>(), out<Bool>(),
    )
    fun ticketCount() = view("ticketCount", emptyList(), out<Uint256>())
    fun getTicket(id: BigInteger) = view(
        "getTicket", listOf(Uint256(id)),
        out<Uint256>(), out<Address>(), out<Uint256>(), out<Uint64>(),
        out<Uint64>(), out<Uint64>(), out<Uint8>(), out<Bool>(),
    )
    fun displayStatus(id: BigInteger) = view("displayStatus", listOf(Uint256(id)), out<Uint8>())
    fun ticketsOf(a: String) = view("ticketsOf", listOf(Address(a)), uint256Array)
    fun fineCount() = view("fineCount", emptyList(), out<Uint256>())
    fun getFine(id: BigInteger) = view(
        "getFine", listOf(Uint256(id)),
        out<Address>(), out<Address>(), out<Uint256>(), out<Uint64>(), out<Uint8>(),
    )
    fun finesOf(a: String) = view("finesOf", listOf(Address(a)), uint256Array)

    // ---- writes ----
    fun addTicketType(name: String, priceWei: BigInteger, validitySeconds: Long) =
        write("addTicketType", Utf8String(name), Uint256(priceWei), Uint32(BigInteger.valueOf(validitySeconds)))
    fun setTicketTypeActive(id: BigInteger, active: Boolean) = write("setTicketTypeActive", Uint256(id), Bool(active))
    fun addInspector(a: String) = write("addInspector", Address(a))
    fun removeInspector(a: String) = write("removeInspector", Address(a))
    fun setFineAmount(amountWei: BigInteger) = write("setFineAmount", Uint256(amountWei))
    fun buyTicket(typeId: BigInteger) = write("buyTicket", Uint256(typeId))
    fun activate(id: BigInteger) = write("activate", Uint256(id))
    fun refund(id: BigInteger) = write("refund", Uint256(id))
    fun settle(id: BigInteger) = write("settle", Uint256(id))
    fun issueFine(passenger: String) = write("issueFine", Address(passenger))
    fun payFine(id: BigInteger) = write("payFine", Uint256(id))
    fun cancelFine(id: BigInteger) = write("cancelFine", Uint256(id))
    fun withdraw(amountWei: BigInteger) = write("withdraw", Uint256(amountWei))
}
