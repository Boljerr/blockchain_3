using System.Diagnostics;
using System.Globalization;
using System.Numerics;
using System.Security.Cryptography;
using System.Text.Json;
using Nethereum.Contracts;
using Nethereum.Hex.HexTypes;
using Nethereum.RPC.Eth.DTOs;
using Nethereum.Web3;

namespace TransitTicketing.Cli;

internal static class GasScenario
{
    internal static async Task RunAsync(
        (string Abi, string Bytecode) artifact, DeploymentSeed network,
        Web3 operatorWallet, Web3 inspectorWallet, Web3 passengerWallet)
    {
        string operatorAddress = operatorWallet.TransactionManager.Account.Address;
        string inspectorAddress = inspectorWallet.TransactionManager.Account.Address;
        string passengerAddress = passengerWallet.TransactionManager.Account.Address;
        string[] addresses = [operatorAddress, inspectorAddress, passengerAddress];
        if (addresses.Distinct(StringComparer.OrdinalIgnoreCase).Count() != addresses.Length)
            throw new ArgumentException("Use different wallets for the operator, inspector and passenger.");

        string revision = await ReadGitAsync("rev-parse HEAD");
        bool workingTreeDirty = (await ReadGitAsync("status --porcelain")).Length != 0;
        string bytecodeSha256 = Convert.ToHexString(SHA256.HashData(Convert.FromHexString(artifact.Bytecode.AsSpan(2))));
        string directory = Path.GetFullPath(Path.Combine("out", "gas"));
        Directory.CreateDirectory(directory);

        const uint refundWindowSeconds = 600;
        const uint validitySeconds = 300;
        var priceWei = Web3.Convert.ToWei(0.001m);
        var fineWei = Web3.Convert.ToWei(0.01m);
        var transactions = new ConfirmedTransactions(network.ChainId);
        var deployment = new DeployContractTransactionBuilder().BuildTransaction(
            artifact.Abi, artifact.Bytecode, operatorAddress, [refundWindowSeconds]);
        var deployReceipt = await SendAsync(operatorWallet, "Deploy gas scenario", deployment);
        var metadata = DeploymentMetadata.FromReceipt(network.Network, network.ChainId, deployReceipt);
        var contract = operatorWallet.Eth.GetContract(artifact.Abi, metadata.Address);
        string reportPath = Path.Combine(directory, $"{metadata.Network}-{metadata.Address}.json");
        var measurements = new List<GasMeasurement>();
        bool completed = false;

        try
        {
            await SendAsync(operatorWallet, "Set fine amount",
                contract.GetFunction("setFineAmount").CreateTransactionInput(operatorAddress, fineWei));
            await SendAsync(operatorWallet, "Register inspector",
                contract.GetFunction("addInspector").CreateTransactionInput(operatorAddress, inspectorAddress));

            await MeasureAsync(operatorWallet, "Add ticket type", "addTicketType", 0, "Demo Single", priceWei, validitySeconds);
            await MeasureAsync(passengerWallet, "First purchase", "buyTicket", priceWei, 0);
            await MeasureAsync(passengerWallet, "Second purchase", "buyTicket", priceWei, 0);
            await MeasureAsync(passengerWallet, "Refund second ticket", "refund", 0, 1);
            // Fine the passenger while their remaining ticket is still unactivated.
            await MeasureAsync(inspectorWallet, "Issue fine", "issueFine", 0, passengerAddress);
            await MeasureAsync(passengerWallet, "Pay fine", "payFine", fineWei, 0);
            await MeasureAsync(passengerWallet, "Activate first ticket", "activate", 0, 0);
            await MeasureAsync(operatorWallet, "Withdraw earnings", "withdraw", 0, priceWei + fineWei);
            completed = true;
        }
        finally
        {
            var report = new
            {
                metadata.Network,
                metadata.ChainId,
                metadata.Address,
                metadata.DeployBlock,
                DeployHash = deployReceipt.TransactionHash,
                Revision = revision,
                WorkingTreeDirty = workingTreeDirty,
                BytecodeSha256 = bytecodeSha256,
                RefundWindowSeconds = refundWindowSeconds,
                ValiditySeconds = validitySeconds,
                TicketPriceWei = priceWei.ToString(CultureInfo.InvariantCulture),
                FineAmountWei = fineWei.ToString(CultureInfo.InvariantCulture),
                Completed = completed,
                Measurements = measurements
            };
            await File.WriteAllTextAsync(reportPath, JsonSerializer.Serialize(report, new JsonSerializerOptions
            {
                PropertyNamingPolicy = JsonNamingPolicy.CamelCase,
                WriteIndented = true
            }));
            Console.WriteLine($"Gas report: {reportPath}");
        }

        async Task<TransactionReceipt> SendAsync(Web3 wallet, string operation, TransactionInput transaction)
        {
            using var timeout = new CancellationTokenSource(TimeSpan.FromMinutes(5));
            return await transactions.SendAsync(wallet, operation, transaction, timeout.Token);
        }

        async Task MeasureAsync(Web3 wallet, string operation, string function, BigInteger valueWei, params object[] arguments)
        {
            var transaction = contract.GetFunction(function).CreateTransactionInput(
                wallet.TransactionManager.Account.Address, null, new HexBigInteger(valueWei), arguments);
            var receipt = await SendAsync(wallet, operation, transaction);
            if (receipt.GasUsed is null || receipt.EffectiveGasPrice is null)
                throw new InvalidOperationException($"Receipt {receipt.TransactionHash} is missing gas data.");

            measurements.Add(new GasMeasurement(operation, receipt.TransactionHash, (long)receipt.GasUsed.Value,
                receipt.EffectiveGasPrice.Value.ToString(CultureInfo.InvariantCulture),
                (receipt.GasUsed.Value * receipt.EffectiveGasPrice.Value).ToString(CultureInfo.InvariantCulture),
                valueWei.ToString(CultureInfo.InvariantCulture)));
        }
    }

    private static async Task<string> ReadGitAsync(string arguments)
    {
        using var git = Process.Start(new ProcessStartInfo("git", arguments)
        {
            RedirectStandardOutput = true,
            UseShellExecute = false,
            CreateNoWindow = true
        }) ?? throw new InvalidOperationException("Could not start Git.");
        string output = await git.StandardOutput.ReadToEndAsync();
        await git.WaitForExitAsync();
        if (git.ExitCode != 0)
            throw new InvalidOperationException("Run the gas scenario from a Git checkout to record the revision.");

        return output.Trim();
    }

    private sealed record GasMeasurement(
        string Operation, string TransactionHash, long GasUsed, string EffectiveGasPrice, string FeeWei, string ValueWei);
}
