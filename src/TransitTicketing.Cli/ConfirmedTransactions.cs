using Nethereum.Hex.HexTypes;
using Nethereum.JsonRpc.Client;
using Nethereum.RPC.Eth.DTOs;
using Nethereum.Web3;

namespace TransitTicketing.Cli;

internal sealed class ConfirmedTransactions(int chainId)
{
    internal HexBigInteger? LastConfirmedBlock { get; set; }

    internal async Task<TransactionReceipt> SendAsync(
        Web3 web3, string operation, TransactionInput transaction, CancellationToken cancellationToken)
    {
        // A load-balanced RPC may estimate at a block before the previous transaction.
        transaction.Gas = LastConfirmedBlock is null
            ? await web3.TransactionManager.EstimateGasAsync(transaction)
            : await EstimateGasAtBlockAsync(web3, transaction, LastConfirmedBlock, cancellationToken);
        if (chainId == DeploymentSeed.Sepolia.ChainId)
            transaction.MaxPriorityFeePerGas = await web3.Client.SendRequestAsync<HexBigInteger>("eth_maxPriorityFeePerGas");

        cancellationToken.ThrowIfCancellationRequested();
        string hash = await web3.TransactionManager.SendTransactionAsync(transaction);
        Console.WriteLine($"{operation}: {hash}");
        var receipt = await web3.TransactionManager.TransactionReceiptService.PollForReceiptAsync(hash, cancellationToken);
        if (receipt.Status?.Value != 1)
            throw new InvalidOperationException($"{operation} reverted in transaction {hash}.");

        LastConfirmedBlock = receipt.BlockNumber;
        return receipt;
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
}
