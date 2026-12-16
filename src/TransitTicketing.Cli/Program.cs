using System.Text;
using Nethereum.RPC.Eth.DTOs;
using Nethereum.Util;
using Nethereum.Web3;
using Nethereum.Web3.Accounts;
using Nethereum.Web3.Accounts.Basic;
using TransitTicketing.Cli;

const string localRpcUrl = "http://127.0.0.1:8545";
const string defaultSepoliaRpcUrl = "https://ethereum-sepolia-rpc.publicnode.com";

try
{
    switch (args)
    {
        case ["deploy-local"]:
            await DeployLocalAsync();
            return 0;
        case ["deploy-sepolia", var keystorePath, var inspectorAddress]:
            await DeploySepoliaAsync(keystorePath, inspectorAddress);
            return 0;
        case ["check-deployment", "local"]:
            await CheckDeploymentAsync(isSepolia: false);
            return 0;
        case ["check-deployment", "sepolia"]:
            await CheckDeploymentAsync(isSepolia: true);
            return 0;
        case ["gas-scenario"]:
            await RunLocalGasScenarioAsync();
            return 0;
        case ["gas-scenario", "--sepolia", var operatorKeystore, var inspectorKeystore, var passengerKeystore]:
            await RunSepoliaGasScenarioAsync(operatorKeystore, inspectorKeystore, passengerKeystore);
            return 0;
        case ["advance-time", var secondsText]:
            if (!uint.TryParse(secondsText, out uint seconds) || seconds == 0)
                throw new ArgumentException("advance-time requires a positive whole number of seconds.");

            await AdvanceTimeAsync(seconds);
            return 0;
        default:
            Console.Error.WriteLine("Usage: dotnet run --project src/TransitTicketing.Cli -- <command>");
            Console.Error.WriteLine("Commands: deploy-local, deploy-sepolia <keystore-path> <inspector-address>, advance-time <seconds>");
            Console.Error.WriteLine("check-deployment <local|sepolia>");
            Console.Error.WriteLine("gas-scenario [--sepolia <operator-keystore> <inspector-keystore> <passenger-keystore>]");
            return 1;
    }
}
catch (Exception error)
{
    Console.Error.WriteLine($"{args[0]} failed. {error.Message}");
    return 1;
}

static async Task<Web3> ConnectToChainAsync(string rpcUrl, int expectedChainId)
{
    var node = new Web3(rpcUrl);
    var chainId = await node.Eth.ChainId.SendRequestAsync();
    if (chainId.Value != expectedChainId)
        throw new InvalidOperationException($"Expected chain {expectedChainId}, got {chainId.Value}.");

    return node;
}

static async Task AdvanceTimeAsync(uint seconds)
{
    var node = await ConnectToChainAsync(localRpcUrl, ContractDeployment.LocalChainId);
    string clientVersion = await node.Client.SendRequestAsync<string>("web3_clientVersion");
    if (!clientVersion.StartsWith("anvil/", StringComparison.OrdinalIgnoreCase))
        throw new InvalidOperationException($"Expected Anvil at {localRpcUrl}, got {clientVersion}.");

    await node.Client.SendRequestAsync<object>("evm_increaseTime", null, seconds);
    await node.Client.SendRequestAsync<object>("evm_mine");

    var block = await node.Eth.Blocks.GetBlockWithTransactionsHashesByNumber.SendRequestAsync(BlockParameter.CreateLatest());
    Console.WriteLine($"Advanced Anvil by {seconds} seconds. Block {block.Number.Value} has Unix timestamp {block.Timestamp.Value}.");
}

static async Task DeployLocalAsync()
{
    var artifact = await ContractDeployment.ReadArtifactAsync();
    var node = await ConnectToChainAsync(localRpcUrl, ContractDeployment.LocalChainId);
    string[] accounts = await ReadLocalAccountsAsync(node);

    Console.WriteLine($"Operator (#0): {accounts[0]}");
    Console.WriteLine($"Inspector (#1): {accounts[1]}");
    Console.WriteLine($"Passenger (#2): {accounts[2]}");
    Console.WriteLine($"Passenger (#3): {accounts[3]}");

    var web3 = new Web3(new BasicAccount(accounts[0]), node.Client);
    await ContractDeployment.DeployAndSeedAsync(artifact, web3, accounts[1], ContractDeployment.LocalChainId);
}

static async Task DeploySepoliaAsync(string keystorePath, string inspectorAddress)
{
    if (!File.Exists(keystorePath))
        throw new FileNotFoundException("The operator keystore file was not found.");

    if (!AddressUtil.Current.IsValidEthereumAddressHexFormat(inspectorAddress) ||
        inspectorAddress == "0x0000000000000000000000000000000000000000")
    {
        throw new ArgumentException("Enter a nonzero Ethereum address for the inspector.");
    }

    var artifact = await ContractDeployment.ReadArtifactAsync();
    var node = await ConnectToSepoliaAsync();
    var web3 = await OpenSepoliaWalletAsync(node, keystorePath, "Operator");

    Console.WriteLine($"Operator: {web3.TransactionManager.Account.Address}");
    Console.WriteLine($"Inspector: {inspectorAddress}");
    await ContractDeployment.DeployAndSeedAsync(artifact, web3, inspectorAddress, ContractDeployment.SepoliaChainId);
}

static async Task CheckDeploymentAsync(bool isSepolia)
{
    string network = isSepolia ? "sepolia" : "localhost";
    int chainId = isSepolia ? ContractDeployment.SepoliaChainId : ContractDeployment.LocalChainId;
    var metadata = await ContractDeployment.ReadDeploymentAsync(network, chainId);
    var node = isSepolia ? await ConnectToSepoliaAsync() : await ConnectToChainAsync(localRpcUrl, chainId);
    await ContractDeployment.CheckOnChainAsync(node, metadata);
}

static async Task RunLocalGasScenarioAsync()
{
    var artifact = await ContractDeployment.ReadArtifactAsync();
    var node = await ConnectToChainAsync(localRpcUrl, ContractDeployment.LocalChainId);
    string[] accounts = await ReadLocalAccountsAsync(node);
    await GasScenario.RunAsync(artifact, "localhost", ContractDeployment.LocalChainId,
        new Web3(new BasicAccount(accounts[0]), node.Client),
        new Web3(new BasicAccount(accounts[1]), node.Client),
        new Web3(new BasicAccount(accounts[2]), node.Client));
}

static async Task RunSepoliaGasScenarioAsync(string operatorKeystore, string inspectorKeystore, string passengerKeystore)
{
    var artifact = await ContractDeployment.ReadArtifactAsync();
    var node = await ConnectToSepoliaAsync();
    var operatorWallet = await OpenSepoliaWalletAsync(node, operatorKeystore, "Operator");
    var inspectorWallet = await OpenSepoliaWalletAsync(node, inspectorKeystore, "Inspector");
    var passengerWallet = await OpenSepoliaWalletAsync(node, passengerKeystore, "Passenger");
    await GasScenario.RunAsync(artifact, "sepolia", ContractDeployment.SepoliaChainId,
        operatorWallet, inspectorWallet, passengerWallet);
}

static async Task<string[]> ReadLocalAccountsAsync(Web3 node)
{
    string[] accounts = await node.Eth.Accounts.SendRequestAsync();
    if (accounts.Length < 4)
        throw new InvalidOperationException("Anvil must expose at least four local accounts.");
    return accounts;
}

static Task<Web3> ConnectToSepoliaAsync()
{
    string rpcUrl = Environment.GetEnvironmentVariable("SEPOLIA_RPC_URL") ?? defaultSepoliaRpcUrl;
    return ConnectToChainAsync(rpcUrl, ContractDeployment.SepoliaChainId);
}

static async Task<Web3> OpenSepoliaWalletAsync(Web3 node, string keystorePath, string role)
{
    string keystoreJson = await File.ReadAllTextAsync(keystorePath);
    var account = Account.LoadFromKeyStore(keystoreJson, ReadKeystorePassword(role), ContractDeployment.SepoliaChainId);
    var web3 = new Web3(account, node.Client);
    web3.TransactionManager.Fee1559SuggestionStrategy = web3.FeeSuggestion.GetSimpleFeeSuggestionStrategy();
    return web3;
}

static string ReadKeystorePassword(string role)
{
    if (Console.IsInputRedirected)
        throw new InvalidOperationException("Use an interactive terminal to unlock the keystore.");

    Console.Write($"{role} keystore password: ");
    var password = new StringBuilder();
    while (true)
    {
        var key = Console.ReadKey(intercept: true);
        if (key.Key == ConsoleKey.Enter)
        {
            Console.WriteLine();
            return password.ToString();
        }

        if (key.Key == ConsoleKey.Backspace && password.Length > 0)
            password.Length--;
        else if (!char.IsControl(key.KeyChar))
            password.Append(key.KeyChar);
    }
}
