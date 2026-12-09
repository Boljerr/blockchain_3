using System.Text.Json;
using Nethereum.Contracts;
using Nethereum.RPC.Eth.DTOs;
using Nethereum.Web3;
using Nethereum.Web3.Accounts.Basic;

if (args is not ["deploy-local"])
{
    Console.Error.WriteLine("Usage: dotnet run --project src/TransitTicketing.Cli -- deploy-local");
    return 1;
}

try
{
    await DeployLocalAsync();
    return 0;
}
catch (Exception error)
{
    Console.Error.WriteLine($"Local deployment failed. {error.Message}");
    return 1;
}

static async Task DeployLocalAsync()
{
    const string rpcUrl = "http://127.0.0.1:8545";
    const int localChainId = 31337;
    const uint refundWindowSeconds = 600;
    const string artifactPath = "out/TransitTicketing.sol/TransitTicketing.json";

    if (!File.Exists(artifactPath))
        throw new FileNotFoundException($"Run forge build from the repository root to create {artifactPath}.");

    using var artifact = JsonDocument.Parse(await File.ReadAllTextAsync(artifactPath));
    string abi = artifact.RootElement.GetProperty("abi").GetRawText();
    string bytecode = artifact.RootElement.GetProperty("bytecode").GetProperty("object").GetString()
        ?? throw new InvalidDataException("The Forge artifact is missing deployment bytecode.");

    var node = new Web3(rpcUrl);
    var chainId = await node.Eth.ChainId.SendRequestAsync();
    if (chainId.Value != localChainId)
        throw new InvalidOperationException($"Expected Anvil chain {localChainId} at {rpcUrl}, got {chainId.Value}.");

    string[] accounts = await node.Eth.Accounts.SendRequestAsync();
    if (accounts.Length < 4)
        throw new InvalidOperationException("Anvil must expose at least four local accounts.");

    string operatorAddress = accounts[0];
    string inspectorAddress = accounts[1];
    var web3 = new Web3(new BasicAccount(operatorAddress), node.Client);
    using var timeout = new CancellationTokenSource(TimeSpan.FromMinutes(1));

    var deployment = new DeployContractTransactionBuilder().BuildTransaction(
        abi, bytecode, operatorAddress, [refundWindowSeconds]);
    var receipt = await SendConfirmedAsync("Deploy TransitTicketing", deployment);
    string address = receipt.ContractAddress;
    if (string.IsNullOrEmpty(address))
        throw new InvalidOperationException("The deployment receipt is missing the contract address.");

    var contract = web3.Eth.GetContract(abi, address);
    var addTicketType = contract.GetFunction("addTicketType");
    await SendConfirmedAsync("Add Single", addTicketType.CreateTransactionInput(
        operatorAddress, "Single", Web3.Convert.ToWei(0.001m), 90u * 60));
    await SendConfirmedAsync("Add Day Pass", addTicketType.CreateTransactionInput(
        operatorAddress, "Day Pass", Web3.Convert.ToWei(0.004m), 24u * 60 * 60));
    await SendConfirmedAsync("Set fine amount", contract.GetFunction("setFineAmount").CreateTransactionInput(
        operatorAddress, Web3.Convert.ToWei(0.01m)));
    await SendConfirmedAsync("Register inspector", contract.GetFunction("addInspector").CreateTransactionInput(
        operatorAddress, inspectorAddress));

    long deployBlock = (long)receipt.BlockNumber.Value;
    string metadata = JsonSerializer.Serialize(
        new { network = "localhost", chainId = localChainId, address, deployBlock },
        new JsonSerializerOptions { WriteIndented = true });
    string metadataPath = await WriteDeploymentAsync(metadata);

    Console.WriteLine($"Contract {address} deployed at block {deployBlock}");
    Console.WriteLine($"Operator (#0): {operatorAddress}");
    Console.WriteLine($"Inspector (#1): {inspectorAddress}");
    Console.WriteLine($"Passenger (#2): {accounts[2]}");
    Console.WriteLine($"Passenger (#3): {accounts[3]}");
    Console.WriteLine($"Android metadata: {metadataPath}");

    async Task<TransactionReceipt> SendConfirmedAsync(string operation, TransactionInput transaction)
    {
        transaction.Gas = await web3.TransactionManager.EstimateGasAsync(transaction);
        var confirmed = await web3.TransactionManager.SendTransactionAndWaitForReceiptAsync(transaction, timeout.Token);
        if (confirmed.Status?.Value != 1)
            throw new InvalidOperationException($"{operation} reverted in transaction {confirmed.TransactionHash}.");

        Console.WriteLine($"{operation}: {confirmed.TransactionHash}");
        return confirmed;
    }
}

static async Task<string> WriteDeploymentAsync(string metadata)
{
    string directory = Path.GetFullPath("out/local");
    Directory.CreateDirectory(directory);
    string deploymentPath = Path.Combine(directory, "deployment.json");
    string temporaryPath = Path.Combine(directory, $"deployment-{Guid.NewGuid():N}.tmp");
    try
    {
        await File.WriteAllTextAsync(temporaryPath, metadata);
        File.Move(temporaryPath, deploymentPath, overwrite: true);
    }
    finally
    {
        File.Delete(temporaryPath);
    }

    return deploymentPath;
}
