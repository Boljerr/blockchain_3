package lt.vu.transitticket

import lt.vu.transitticket.chain.ContractErrors
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.web3j.abi.FunctionEncoder
import org.web3j.abi.datatypes.generated.Uint256
import java.io.File
import java.math.BigInteger

class ContractErrorsTest {
    @Test fun `simple error decodes`() {
        assertEquals("Only the operator can do this.", ContractErrors.decode(ContractErrors.selector("NotOperator()")))
    }

    @Test fun `error with parameters decodes`() {
        val data = ContractErrors.selector("WrongPayment(uint256,uint256)") +
            FunctionEncoder.encodeConstructor(listOf(Uint256(BigInteger("1000000000000000")), Uint256(BigInteger.ZERO)))
        assertEquals("Wrong amount: expected 0.001 ETH, sent 0 ETH.", ContractErrors.decode(data))
    }

    @Test fun `selector inside a node error message is found`() {
        val msg = "execution reverted: custom error " + ContractErrors.selector("NotInspector()")
        assertEquals("Only a registered inspector can do this.", ContractErrors.decode(msg))
    }

    @Test fun `missing parameters fall back instead of crashing`() {
        assertEquals(
            "The contract rejected this action (WrongPayment).",
            ContractErrors.decode(ContractErrors.selector("WrongPayment(uint256,uint256)")),
        )
    }

    @Test fun `unknown selector and no data fall back`() {
        assertTrue(ContractErrors.decode("0xdeadbeef").startsWith("The contract rejected this action"))
        assertEquals("The contract rejected this action.", ContractErrors.decode(null))
    }

    /** Fails when the contract gains or renames an error the app does not know. */
    @Test fun `app knows every error in the compiled ABI`() {
        val artifact = File("../../artifacts/contracts/TransitTicketing.sol/TransitTicketing.json")
        assumeTrue("run npx hardhat compile first", artifact.exists())
        val abi = JSONObject(artifact.readText()).getJSONArray("abi")
        val missing = (0 until abi.length()).map { abi.getJSONObject(it) }
            .filter { it.getString("type") == "error" }
            .map { e ->
                val inputs = e.getJSONArray("inputs")
                e.getString("name") + "(" + (0 until inputs.length()).joinToString(",") { inputs.getJSONObject(it).getString("type") } + ")"
            }
            .filterNot { it in ContractErrors.knownSignatures }
        assertTrue("Missing in ContractErrors: $missing", missing.isEmpty())
    }
}
