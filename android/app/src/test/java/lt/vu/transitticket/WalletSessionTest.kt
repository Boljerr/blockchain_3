package lt.vu.transitticket

import lt.vu.transitticket.wallet.WalletSession
import lt.vu.transitticket.wallet.accountOrNull
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class WalletSessionTest {
    private val address = "0x3C44CdDdB6a900fa2b585dd299e03d12FA4293BC"

    @Test fun `session without a usable address is not connected`() {
        listOf("", " ", "0x").forEach { assertNull("'$it'", accountOrNull(it, "eip155:31337")) }
    }

    @Test fun `session with an address is connected`() {
        assertEquals(WalletSession.Account(address, "eip155:31337"), accountOrNull(address, "eip155:31337"))
        assertEquals(WalletSession.Account(address.lowercase(), "eip155:1"), accountOrNull(address.lowercase(), "eip155:1"))
    }
}
