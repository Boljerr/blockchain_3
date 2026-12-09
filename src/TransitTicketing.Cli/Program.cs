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
        case ["deploy-sepolia", var keystorePath, var inspectorAddress, "--resume", var deploymentHash]:
            await DeploySepoliaAsync(keystorePath, inspectorAddress, deploymentHash);
            return 0;
        case ["advance-time", var secondsText]:
            if (!uint.TryParse(secondsText, out uint seconds) || seconds == 0)
                throw new ArgumentException("advance-time requires a positive whole number of seconds.");

            await AdvanceTimeAsync(seconds);
            return 0;
        default:
            Console.Error.WriteLine("Usage: dotnet run --project src/TransitTicketing.Cli -- <command>");
            Console.Error.WriteLine("Commands: deploy-local, deploy-sepolia <keystore-path> <inspector-address> [--resume <deployment-hash>], advance-time <seconds>");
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
    var node = await ConnectToChainAsync(localRpcUrl, DeploymentSeed.Local.ChainId);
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
    var seed = DeploymentSeed.Local;
    var artifact = await ContractDeployment.ReadArtifactAsync();
    var node = await ConnectToChainAsync(localRpcUrl, seed.ChainId);
    string[] accounts = await node.Eth.Accounts.SendRequestAsync();
    if (accounts.Length < 4)
        throw new InvalidOperationException("Anvil must expose at least four local accounts.");

    Console.WriteLine($"Operator (#0): {accounts[0]}");
    Console.WriteLine($"Inspector (#1): {accounts[1]}");
    Console.WriteLine($"Passenger (#2): {accounts[2]}");
    Console.WriteLine($"Passenger (#3): {accounts[3]}");

    var web3 = new Web3(new BasicAccount(accounts[0]), node.Client);
    await ContractDeployment.DeployAndSeedAsync(artifact, web3, accounts[1], seed);
}

static async Task DeploySepoliaAsync(string keystorePath, string inspectorAddress, string? deploymentHash = null)
{
    if (!File.Exists(keystorePath))
        throw new FileNotFoundException("The operator keystore file was not found.");

    if (!AddressUtil.Current.IsValidEthereumAddressHexFormat(inspectorAddress) ||
        inspectorAddress == "0x0000000000000000000000000000000000000000")
    {
        throw new ArgumentException("Enter a nonzero Ethereum address for the inspector.");
    }

    var seed = DeploymentSeed.Sepolia;
    var artifact = await ContractDeployment.ReadArtifactAsync();
    string rpcUrl = Environment.GetEnvironmentVariable("SEPOLIA_RPC_URL") ?? defaultSepoliaRpcUrl;
    var node = await ConnectToChainAsync(rpcUrl, seed.ChainId);
    string keystoreJson = await File.ReadAllTextAsync(keystorePath);
    var account = Account.LoadFromKeyStore(keystoreJson, ReadKeystorePassword(), seed.ChainId);
    var web3 = new Web3(account, node.Client);
    // The latest-block strategy avoids fee history requests ahead of a lagging RPC replica.
    web3.TransactionManager.Fee1559SuggestionStrategy = web3.FeeSuggestion.GetSimpleFeeSuggestionStrategy();

    Console.WriteLine($"Operator: {account.Address}");
    Console.WriteLine($"Inspector: {inspectorAddress}");
    await ContractDeployment.DeployAndSeedAsync(artifact, web3, inspectorAddress, seed, deploymentHash);
}

static string ReadKeystorePassword()
{
    if (Console.IsInputRedirected)
        throw new InvalidOperationException("Run deploy-sepolia in an interactive terminal to unlock the keystore.");

    Console.Write("Operator keystore password: ");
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
