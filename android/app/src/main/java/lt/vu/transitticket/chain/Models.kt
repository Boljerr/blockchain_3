package lt.vu.transitticket.chain

import java.math.BigInteger

/** Order must match the Solidity enums exactly: the contract returns the index. */
enum class DisplayStatus { NONE, PURCHASED, ACTIVE, EXPIRED, REFUNDED }
enum class TicketStatus { NONE, PURCHASED, ACTIVE, REFUNDED }
enum class FineStatus { NONE, ISSUED, PAID, CANCELLED }
enum class Role { OPERATOR, INSPECTOR, PASSENGER }

data class TicketType(
    val id: BigInteger, val name: String, val priceWei: BigInteger,
    val validitySeconds: Long, val active: Boolean,
)

data class Ticket(
    val id: BigInteger, val typeId: BigInteger, val owner: String, val paidWei: BigInteger,
    val purchasedAt: Long, val activatedAt: Long, val expiresAt: Long,
    val settled: Boolean, val status: DisplayStatus,
)

data class Fine(
    val id: BigInteger, val passenger: String, val inspector: String,
    val amountWei: BigInteger, val issuedAt: Long, val status: FineStatus,
)

data class Funds(
    val earnedWei: BigInteger, val refundableWei: BigInteger, val balanceWei: BigInteger,
    val fineAmountWei: BigInteger, val refundWindowSeconds: Long,
)
