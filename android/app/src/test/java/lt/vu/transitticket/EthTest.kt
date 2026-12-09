package lt.vu.transitticket

import lt.vu.transitticket.util.formatDuration
import lt.vu.transitticket.util.parseEthToWei
import lt.vu.transitticket.util.shortAddress
import lt.vu.transitticket.util.toEth
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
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
