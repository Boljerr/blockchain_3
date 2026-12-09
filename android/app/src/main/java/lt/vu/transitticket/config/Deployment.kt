package lt.vu.transitticket.config

import android.content.Context
import lt.vu.transitticket.BuildConfig
import org.json.JSONObject

data class Deployment(
    val network: String,
    val chainId: Long,
    val address: String,
    val deployBlock: Long,
)

object DeploymentLoader {
    fun load(context: Context): Deployment {
        val text = context.assets.open("deployment.json").bufferedReader().use { it.readText() }
        val json = JSONObject(text)
        val deployment = Deployment(
            network = json.getString("network"),
            chainId = json.getLong("chainId"),
            address = json.getString("address"),
            deployBlock = json.optLong("deployBlock", 0L),
        )
        check(deployment.chainId == BuildConfig.CHAIN_ID) {
            "deployment.json is for chain ${deployment.chainId}, this build expects ${BuildConfig.CHAIN_ID}"
        }
        return deployment
    }
}
