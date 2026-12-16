package lt.vu.transitticket

import lt.vu.transitticket.util.formatDuration
import lt.vu.transitticket.util.isAddress
import lt.vu.transitticket.util.parseEthToWei
import lt.vu.transitticket.util.shortAddress
import lt.vu.transitticket.util.toEth
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.math.BigInteger

class EthTest {
    @Test fun `parses ETH to wei`() {
        assertEquals(BigInteger.TEN.pow(15), parseEthToWei("0.001"))
        assertEquals(BigInteger.TEN.pow(17).multiply(BigInteger.valueOf(5)), parseEthToWei("0,5"))
        assertEquals(BigInteger.ONE, parseEthToWei("0.000000000000000001"))
    }

    @Test fun `rejects bad amounts`() {
        listOf("", " ", "0", "-1", "abc", "0.0000000000000000001").forEach { assertNull(it, parseEthToWei(it)) }
    }

    @Test fun `formats wei as ETH`() {
        assertEquals("0", BigInteger.ZERO.toEth())
        assertEquals("0.001", BigInteger.TEN.pow(15).toEth())
        assertEquals("10000", BigInteger.TEN.pow(22).toEth())
        assertEquals("9999.9987", BigInteger("9999998765432109876543").toEth(4))
        assertEquals("0", BigInteger.ONE.toEth(4))
    }

    @Test fun `accepts only addresses with a correct checksum or none`() {
        val ok = "0x3C44CdDdB6a900fa2b585dd299e03d12FA4293BC"
        listOf(ok, " $ok ", ok.lowercase(), "0x" + ok.drop(2).uppercase()).forEach { assertTrue(it, isAddress(it)) }
        listOf("", "0x", ok.dropLast(1), ok.replace("CdD", "cdD")).forEach { assertFalse(it, isAddress(it)) }
    }

    @Test fun `formats durations`() {
        assertEquals("1 h 30 min", formatDuration(5400))
        assertEquals("1 min 5 s", formatDuration(65))
        assertEquals("45 s", formatDuration(45))
        assertEquals("0 s", formatDuration(-3))
    }

    @Test fun `shortens addresses`() {
        assertEquals("0x3C44…93BC", "0x3C44CdDdB6a900fa2b585dd299e03d12FA4293BC".shortAddress())
    }
}
