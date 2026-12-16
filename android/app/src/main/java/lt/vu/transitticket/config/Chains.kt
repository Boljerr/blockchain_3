package lt.vu.transitticket.config

import com.reown.appkit.client.Modal
import com.reown.appkit.utils.EthUtils
import lt.vu.transitticket.BuildConfig

val appChain = Modal.Model.Chain(
    chainName = BuildConfig.CHAIN_NAME,
    chainNamespace = "eip155",
    chainReference = BuildConfig.CHAIN_ID.toString(),
    requiredMethods = EthUtils.ethRequiredMethods,
    optionalMethods = EthUtils.ethOptionalMethods,
    events = EthUtils.ethEvents,
    token = Modal.Model.Token(name = "Ether", symbol = "ETH", decimal = 18),
    rpcUrl = BuildConfig.RPC_URL,
    blockExplorerUrl = BuildConfig.EXPLORER_URL.ifEmpty { null },
)
