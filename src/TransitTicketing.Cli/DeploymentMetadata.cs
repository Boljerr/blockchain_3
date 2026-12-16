using System.Text.Json;
using Nethereum.RPC.Eth.DTOs;
using Nethereum.Util;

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

    public static DeploymentMetadata FromJson(string json, string network, int chainId)
    {
        var metadata = JsonSerializer.Deserialize<DeploymentMetadata>(json, JsonOptions)
            ?? throw new InvalidDataException("Deployment metadata is empty.");

        if (metadata.Network != network || metadata.ChainId != chainId)
        {
            throw new InvalidDataException(
                $"Expected metadata for {network} (chain {chainId}), got {metadata.Network} (chain {metadata.ChainId}).");
        }

        if (string.IsNullOrEmpty(metadata.Address) ||
            !metadata.Address.StartsWith("0x", StringComparison.OrdinalIgnoreCase) ||
            !AddressUtil.Current.IsValidEthereumAddressHexFormat(metadata.Address) ||
            string.Equals(metadata.Address, "0x0000000000000000000000000000000000000000", StringComparison.OrdinalIgnoreCase))
        {
            throw new InvalidDataException("Deployment metadata must contain a nonzero Ethereum address.");
        }

        if (metadata.DeployBlock <= 0)
            throw new InvalidDataException("Deployment metadata must contain a positive deployBlock.");

        return metadata;
    }

    public string ToJson() => JsonSerializer.Serialize(this, JsonOptions);
}
