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

fun BigInteger.toEth(decimals: Int = 18): String =
    Convert.fromWei(BigDecimal(this), Convert.Unit.ETHER).setScale(decimals, RoundingMode.DOWN).stripTrailingZeros().toPlainString()

fun parseEthToWei(text: String): BigInteger? = runCatching {
    Convert.toWei(text.trim().replace(',', '.'), Convert.Unit.ETHER).toBigIntegerExact()
}.getOrNull()?.takeIf { it.signum() > 0 }

fun String.shortAddress(): String = if (length > 12) "${take(6)}…${takeLast(4)}" else this

fun isAddress(text: String): Boolean {
    val address = text.trim()
    if (!WalletUtils.isValidAddress(address)) return false
    val hex = Numeric.cleanHexPrefix(address)
    return hex == hex.lowercase() || hex == hex.uppercase() || "0x$hex" == Keys.toChecksumAddress(address)
}

fun sameAddress(a: String?, b: String?): Boolean = a != null && b != null && a.equals(b, ignoreCase = true)

fun formatDuration(seconds: Long): String {
    if (seconds <= 0) return "0 s"
    val h = seconds / 3600; val m = (seconds % 3600) / 60; val s = seconds % 60
    return when {
        h > 0 -> "$h h $m min"
        m > 0 -> "$m min $s s"
        else -> "$s s"
    }
}

fun formatDateTime(epochSeconds: Long): String =
    DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(epochSeconds * 1000))
fun formatTime(epochSeconds: Long): String = DateFormat.getTimeInstance(DateFormat.SHORT).format(Date(epochSeconds * 1000))
