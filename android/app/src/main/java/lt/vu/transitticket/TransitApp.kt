package lt.vu.transitticket

import android.app.Application
import android.util.Log
import com.reown.android.Core
import com.reown.android.CoreClient
import com.reown.appkit.client.AppKit
import com.reown.appkit.client.Modal
import lt.vu.transitticket.config.appChain

const val TAG = "TransitTicket"

class TransitApp : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        // Without it AppKit init fails quietly and the app crashes later on Connect with an unrelated Koin error.
        check(BuildConfig.REOWN_PROJECT_ID.isNotBlank()) { "REOWN_PROJECT_ID is empty: set it in android/local.properties and rebuild" }
        CoreClient.initialize(
            application = this,
            projectId = BuildConfig.REOWN_PROJECT_ID,
            metaData = Core.Model.AppMetaData(
                name = "Transit Ticket",
                description = "Public transport tickets on Ethereum",
                url = "https://github.com/Boljerr/blockchain_3",
                icons = listOf("https://github.com/OWNER.png"),       // TODO: any public image
                redirect = BuildConfig.DEEP_LINK,
            ),
        ) { Log.e(TAG, "CoreClient init failed", it.throwable) }
        AppKit.initialize(Modal.Params.Init(core = CoreClient)) { Log.e(TAG, "AppKit init failed", it.throwable) }
        AppKit.setChains(listOf(appChain))
        container = AppContainer(this)
    }
}
