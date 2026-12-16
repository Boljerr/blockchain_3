using Nethereum.Hex.HexTypes;
using Nethereum.JsonRpc.Client;
using Nethereum.RPC.Eth.DTOs;
using Nethereum.Web3;

namespace TransitTicketing.Cli;

internal sealed class ConfirmedTransactions
{
    private readonly int chainId;
    private HexBigInteger? lastConfirmedBlock;

    internal ConfirmedTransactions(int chainId)
    {
        this.chainId = chainId;
    }

    internal async Task<TransactionReceipt> SendAsync(
        Web3 web3, string operation, TransactionInput transaction, CancellationToken cancellationToken)
    {
        if (lastConfirmedBlock is null)
            transaction.Gas = await web3.TransactionManager.EstimateGasAsync(transaction);
        else
            transaction.Gas = await EstimateGasAtBlockAsync(web3, transaction, lastConfirmedBlock, cancellationToken);

        if (chainId == ContractDeployment.SepoliaChainId)
            transaction.MaxPriorityFeePerGas = await web3.Client.SendRequestAsync<HexBigInteger>("eth_maxPriorityFeePerGas");

        cancellationToken.ThrowIfCancellationRequested();
        string hash = await web3.TransactionManager.SendTransactionAsync(transaction);
        Console.Error.WriteLine($"{operation}: {hash}");
        var receipt = await web3.TransactionManager.TransactionReceiptService.PollForReceiptAsync(hash, cancellationToken);
        if (receipt.Status is null || receipt.Status.Value != 1)
            throw new InvalidOperationException($"{operation} reverted in transaction {hash}.");

        lastConfirmedBlock = receipt.BlockNumber;
        return receipt;
    }

    private static async Task<HexBigInteger> EstimateGasAtBlockAsync(
        Web3 web3, TransactionInput transaction, HexBigInteger block, CancellationToken cancellationToken)
    {
        const int maxRetries = 5;
        int retries = 0;
        while (true)
        {
            try
            {
                return await web3.Client.SendRequestAsync<HexBigInteger>("eth_estimateGas", null, transaction, block.HexValue);
            }
            catch (RpcResponseException error)
            {
                bool blockUnavailable = error.Message.Contains("not found", StringComparison.OrdinalIgnoreCase) ||
                    error.Message.Contains("unknown block", StringComparison.OrdinalIgnoreCase) ||
                    error.Message.Contains("beyond head block", StringComparison.OrdinalIgnoreCase);
                if (!blockUnavailable || retries == maxRetries)
                    throw;

                retries++;
                await Task.Delay(TimeSpan.FromSeconds(2), cancellationToken);
            }
        }
    }
}
