using System.Text.Json;
using Nethereum.Contracts;
using Nethereum.RPC.Eth.DTOs;
using Nethereum.Web3;

namespace TransitTicketing.Cli;

internal static class ContractDeployment
{
    internal const int LocalChainId = 31337;
    internal const int SepoliaChainId = 11155111;

    internal static async Task DeployAndSeedAsync(
        (string Abi, string Bytecode) artifact, Web3 web3, string inspectorAddress, int chainId)
    {
        string operatorAddress = web3.TransactionManager.Account.Address;
        bool isSepolia = chainId == SepoliaChainId;
        string network = isSepolia ? "sepolia" : "localhost";
        uint refundWindowSeconds = isSepolia ? 120u : 600u;
        int timeoutMinutes = isSepolia ? 5 : 1;

        using var timeout = new CancellationTokenSource(TimeSpan.FromMinutes(timeoutMinutes));
        var transactions = new ConfirmedTransactions(chainId);

        var deployment = new DeployContractTransactionBuilder().BuildTransaction(
            artifact.Abi, artifact.Bytecode, operatorAddress, new object[] { refundWindowSeconds });
        var receipt = await SendConfirmedAsync("Deploy TransitTicketing", deployment);
        var metadata = DeploymentMetadata.FromReceipt(network, chainId, receipt);
        Console.WriteLine($"Contract {metadata.Address} deployed at block {metadata.DeployBlock}");

        var contract = web3.Eth.GetContract(artifact.Abi, metadata.Address);
        var addTicketType = contract.GetFunction("addTicketType");
        if (isSepolia)
        {
            await AddTicketTypeAsync("Demo Single", priceEth: 0.001m, validitySeconds: 5 * 60);
        }
        else
        {
            await AddTicketTypeAsync("Single", priceEth: 0.001m, validitySeconds: 90 * 60);
            await AddTicketTypeAsync("Day Pass", priceEth: 0.004m, validitySeconds: 24 * 60 * 60);
        }

        var fineAmountWei = Web3.Convert.ToWei(0.01m);
        var setFine = contract.GetFunction("setFineAmount");
        var setFineTransaction = setFine.CreateTransactionInput(operatorAddress, fineAmountWei);
        await SendConfirmedAsync("Set fine amount", setFineTransaction);

        var addInspector = contract.GetFunction("addInspector");
        var addInspectorTransaction = addInspector.CreateTransactionInput(operatorAddress, inspectorAddress);
        await SendConfirmedAsync("Register inspector", addInspectorTransaction);

        string metadataPath = await WriteDeploymentAsync(metadata);
        Console.WriteLine($"Android metadata: {metadataPath}");

        async Task AddTicketTypeAsync(string name, decimal priceEth, uint validitySeconds)
        {
            var priceWei = Web3.Convert.ToWei(priceEth);
            var transaction = addTicketType.CreateTransactionInput(operatorAddress, name, priceWei, validitySeconds);
            await SendConfirmedAsync($"Add {name}", transaction);
        }

        Task<TransactionReceipt> SendConfirmedAsync(string operation, TransactionInput transaction)
        {
            return transactions.SendAsync(web3, operation, transaction, timeout.Token);
        }
    }

    internal static async Task<(string Abi, string Bytecode)> ReadArtifactAsync()
    {
        const string artifactPath = "out/TransitTicketing.sol/TransitTicketing.json";
        if (!File.Exists(artifactPath))
            throw new FileNotFoundException($"Run forge build from the repository root to create {artifactPath}.");

        using var artifact = JsonDocument.Parse(await File.ReadAllTextAsync(artifactPath));
        var root = artifact.RootElement;
        string abi = root.GetProperty("abi").GetRawText();
        var bytecode = root.GetProperty("bytecode").GetProperty("object").GetString();
        if (bytecode is null)
            throw new InvalidDataException("The Forge artifact is missing deployment bytecode.");

        return (abi, bytecode);
    }

    private static async Task<string> WriteDeploymentAsync(DeploymentMetadata metadata)
    {
        string folder = metadata.Network == "localhost" ? "local" : metadata.Network;
        string directory = Path.GetFullPath(Path.Combine("out", folder));
        Directory.CreateDirectory(directory);
        string deploymentPath = Path.Combine(directory, "deployment.json");
        string temporaryPath = Path.Combine(directory, $"deployment-{Guid.NewGuid():N}.tmp");
        try
        {
            await File.WriteAllTextAsync(temporaryPath, metadata.ToJson());
            File.Move(temporaryPath, deploymentPath, overwrite: true);
        }
        finally
        {
            File.Delete(temporaryPath);
        }

        return deploymentPath;
    }
}
