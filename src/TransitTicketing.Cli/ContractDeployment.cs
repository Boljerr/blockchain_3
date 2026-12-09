using System.Numerics;
using System.Text.Json;
using Nethereum.Contracts;
using Nethereum.Hex.HexTypes;
using Nethereum.JsonRpc.Client;
using Nethereum.RPC.Eth.DTOs;
using Nethereum.Web3;

namespace TransitTicketing.Cli;

internal static class ContractDeployment
{
    internal static async Task DeployAndSeedAsync(
        (string Abi, string Bytecode) artifact,
        Web3 web3,
        string inspectorAddress,
        DeploymentSeed seed,
        string? deploymentHash = null)
    {
        string operatorAddress = web3.TransactionManager.Account.Address;
        TransactionReceipt? existingDeployment = null;
        if (deploymentHash is not null)
        {
            existingDeployment = await web3.Eth.Transactions.GetTransactionReceipt.SendRequestAsync(deploymentHash);
            if (existingDeployment?.Status?.Value != 1 || string.IsNullOrEmpty(existingDeployment.ContractAddress) ||
                !string.Equals(existingDeployment.From, operatorAddress, StringComparison.OrdinalIgnoreCase))
            {
                throw new InvalidOperationException("Resume requires a successful deployment receipt from the operator account.");
            }
        }

        bool isSepolia = seed.ChainId == DeploymentSeed.Sepolia.ChainId;
        using var timeout = new CancellationTokenSource(TimeSpan.FromMinutes(isSepolia ? 5 : 1));
        HexBigInteger? lastConfirmedBlock = null;

        var receipt = existingDeployment ?? await SendConfirmedAsync("Deploy TransitTicketing",
            new DeployContractTransactionBuilder().BuildTransaction(
                artifact.Abi, artifact.Bytecode, operatorAddress, [seed.RefundWindowSeconds]));
        var metadata = DeploymentMetadata.FromReceipt(seed.Network, seed.ChainId, receipt);
        Console.WriteLine($"Contract {metadata.Address} deployed at block {metadata.DeployBlock}");
        lastConfirmedBlock = receipt.BlockNumber;

        var contract = web3.Eth.GetContract(artifact.Abi, metadata.Address);
        var fineAmount = Web3.Convert.ToWei(0.01m);
        var (existingTypes, fineConfigured, inspectorRegistered) = existingDeployment is null
            ? (0, false, false)
            : await ReadSepoliaSeedAsync();

        var addTicketType = contract.GetFunction("addTicketType");
        foreach (var ticketType in seed.TicketTypes.Skip(existingTypes))
        {
            await SendConfirmedAsync($"Add {ticketType.Name}", addTicketType.CreateTransactionInput(
                operatorAddress, ticketType.Name, Web3.Convert.ToWei(ticketType.PriceEth), ticketType.ValiditySeconds));
        }
        if (!fineConfigured)
            await SendConfirmedAsync("Set fine amount", contract.GetFunction("setFineAmount").CreateTransactionInput(operatorAddress, fineAmount));
        if (!inspectorRegistered)
            await SendConfirmedAsync("Register inspector", contract.GetFunction("addInspector").CreateTransactionInput(operatorAddress, inspectorAddress));

        string metadataPath = await WriteDeploymentAsync(metadata);
        Console.WriteLine($"Android metadata: {metadataPath}");

        async Task<(int ExistingTypes, bool FineConfigured, bool InspectorRegistered)> ReadSepoliaSeedAsync()
        {
            var latestBlock = await web3.Eth.Blocks.GetBlockNumber.SendRequestAsync();
            lastConfirmedBlock = latestBlock.Value > receipt.BlockNumber.Value ? latestBlock : receipt.BlockNumber;
            var block = new BlockParameter(lastConfirmedBlock);
            string operatorOnChain = await contract.GetFunction("operator").CallAsync<string>(block);
            var refundWindowOnChain = await contract.GetFunction("refundWindow").CallAsync<uint>(block);
            if (!string.Equals(operatorOnChain, operatorAddress, StringComparison.OrdinalIgnoreCase) ||
                refundWindowOnChain != seed.RefundWindowSeconds)
            {
                throw new InvalidOperationException("The deployed contract does not match the operator or refund window.");
            }

            // A Sepolia deployment seeds a single demo ticket type.
            var count = await contract.GetFunction("ticketTypeCount").CallAsync<BigInteger>(block);
            if (count > 1)
                throw new InvalidOperationException("The existing ticket catalog differs from the deployment seed.");

            if (count == 1)
            {
                var actual = await contract.GetFunction("getTicketType").CallDecodingToDefaultAsync(block, 0);
                var expected = seed.TicketTypes[0];
                if ((string)actual[0].Result != expected.Name || (BigInteger)actual[1].Result != Web3.Convert.ToWei(expected.PriceEth) ||
                    (BigInteger)actual[2].Result != expected.ValiditySeconds || !(bool)actual[3].Result)
                {
                    throw new InvalidOperationException("The existing ticket catalog differs from the deployment seed.");
                }
            }

            var currentFine = await contract.GetFunction("fineAmountWei").CallAsync<BigInteger>(block);
            if (currentFine != 0 && currentFine != fineAmount)
                throw new InvalidOperationException("The existing fine amount differs from the deployment seed.");

            bool inspectorOnChain = await contract.GetFunction("isInspector").CallAsync<bool>(block, inspectorAddress);
            return ((int)count, currentFine != 0, inspectorOnChain);
        }

        async Task<TransactionReceipt> SendConfirmedAsync(string operation, TransactionInput transaction)
        {
            // A load-balanced RPC may estimate at a block before the previous transaction.
            transaction.Gas = lastConfirmedBlock is null
                ? await web3.TransactionManager.EstimateGasAsync(transaction)
                : await EstimateGasAtBlockAsync(web3, transaction, lastConfirmedBlock, timeout.Token);
            if (isSepolia)
                transaction.MaxPriorityFeePerGas = await web3.Client.SendRequestAsync<HexBigInteger>("eth_maxPriorityFeePerGas");

            timeout.Token.ThrowIfCancellationRequested();
            string hash = await web3.TransactionManager.SendTransactionAsync(transaction);
            Console.WriteLine($"{operation}: {hash}");
            var confirmed = await web3.TransactionManager.TransactionReceiptService.PollForReceiptAsync(hash, timeout.Token);
            if (confirmed.Status?.Value != 1)
                throw new InvalidOperationException($"{operation} reverted in transaction {confirmed.TransactionHash}.");

            lastConfirmedBlock = confirmed.BlockNumber;
            return confirmed;
        }
    }

    private static async Task<HexBigInteger> EstimateGasAtBlockAsync(
        Web3 web3, TransactionInput transaction, HexBigInteger block, CancellationToken cancellationToken)
    {
        for (int attempt = 0; ; attempt++)
        {
            try
            {
                return await web3.Client.SendRequestAsync<HexBigInteger>("eth_estimateGas", null, transaction, block.HexValue);
            }
            catch (RpcResponseException error) when (attempt < 5 &&
                (error.Message.Contains("not found", StringComparison.OrdinalIgnoreCase) ||
                 error.Message.Contains("unknown block", StringComparison.OrdinalIgnoreCase) ||
                 error.Message.Contains("beyond head block", StringComparison.OrdinalIgnoreCase)))
            {
                await Task.Delay(TimeSpan.FromSeconds(2), cancellationToken);
            }
        }
    }

    internal static async Task<(string Abi, string Bytecode)> ReadArtifactAsync()
    {
        const string artifactPath = "out/TransitTicketing.sol/TransitTicketing.json";
        if (!File.Exists(artifactPath))
            throw new FileNotFoundException($"Run forge build from the repository root to create {artifactPath}.");

        using var artifact = JsonDocument.Parse(await File.ReadAllTextAsync(artifactPath));
        string abi = artifact.RootElement.GetProperty("abi").GetRawText();
        string bytecode = artifact.RootElement.GetProperty("bytecode").GetProperty("object").GetString()
            ?? throw new InvalidDataException("The Forge artifact is missing deployment bytecode.");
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

internal sealed record DeploymentSeed(
    string Network, int ChainId, uint RefundWindowSeconds,
    (string Name, decimal PriceEth, uint ValiditySeconds)[] TicketTypes)
{
    internal static DeploymentSeed Local { get; } = new("localhost", 31337, 600,
        [("Single", 0.001m, 90u * 60), ("Day Pass", 0.004m, 24u * 60 * 60)]);

    internal static DeploymentSeed Sepolia { get; } = new("sepolia", 11155111, 120,
        [("Demo Single", 0.001m, 5u * 60)]);
}
