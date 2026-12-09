using System.Text.Json;
using Nethereum.RPC.Eth.DTOs;

namespace TransitTicketing.Cli;

public sealed record DeploymentMetadata(string Network, int ChainId, string Address, long DeployBlock)
{
    private static readonly JsonSerializerOptions JsonOptions = new()
    {
        PropertyNamingPolicy = JsonNamingPolicy.CamelCase,
        WriteIndented = true
    };

    public static DeploymentMetadata FromReceipt(string network, int chainId, TransactionReceipt receipt)
    {
        if (string.IsNullOrEmpty(receipt.ContractAddress) || receipt.BlockNumber is null)
            throw new InvalidOperationException("The deployment receipt is missing the contract address or block number.");

        return new DeploymentMetadata(network, chainId, receipt.ContractAddress, (long)receipt.BlockNumber.Value);
    }

    public string ToJson() => JsonSerializer.Serialize(this, JsonOptions);
}
