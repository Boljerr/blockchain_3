package lt.vu.transitticket.util

import org.web3j.crypto.Keys
import org.web3j.crypto.WalletUtils
import org.web3j.utils.Convert
import org.web3j.utils.Numeric
import java.math.BigDecimal
import java.math.BigInteger
import java.math.RoundingMode
import java.text.DateFormat
import java.util.Date

/** Exact by default; fewer [decimals] round down, so a balance never looks bigger than it is. */
fun BigInteger.toEth(decimals: Int = 18): String =
    Convert.fromWei(BigDecimal(this), Convert.Unit.ETHER).setScale(decimals, RoundingMode.DOWN).stripTrailingZeros().toPlainString()

/** "0.001" or "0,001" → wei. Null for empty, negative, zero or more than 18 decimals. */
fun parseEthToWei(text: String): BigInteger? = runCatching {
    Convert.toWei(text.trim().replace(',', '.'), Convert.Unit.ETHER).toBigIntegerExact()
}.getOrNull()?.takeIf { it.signum() > 0 }

fun String.shortAddress(): String = if (length > 12) "${take(6)}…${takeLast(4)}" else this

/** Mixed-case addresses must match their EIP-55 checksum, which catches typos; one-case addresses carry none. */
fun isAddress(text: String): Boolean {
    val address = text.trim()
    if (!WalletUtils.isValidAddress(address)) return false
    val hex = Numeric.cleanHexPrefix(address)
    return hex == hex.lowercase() || hex == hex.uppercase() || "0x$hex" == Keys.toChecksumAddress(address)
}

fun sameAddress(a: String?, b: String?): Boolean = a != null && b != null && a.equals(b, ignoreCase = true)

/** 5400 → "1 h 30 min"; 45 → "45 s". */
fun formatDuration(seconds: Long): String {
    if (seconds <= 0) return "0 s"
    val h = seconds / 3600; val m = (seconds % 3600) / 60; val s = seconds % 60
    return when {
        h > 0 -> "$h h $m min"
        m > 0 -> "$m min $s s"
        else -> "$s s"
    }
}

/** Chain timestamp (seconds) → "Dec 2, 2026, 14:32" in the phone's locale. */
fun formatDateTime(epochSeconds: Long): String =
    DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(epochSeconds * 1000))
fun formatTime(epochSeconds: Long): String = DateFormat.getTimeInstance(DateFormat.SHORT).format(Date(epochSeconds * 1000))
