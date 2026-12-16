using System.Text.Json;
using Nethereum.Hex.HexTypes;
using Nethereum.RPC.Eth.DTOs;
using TransitTicketing.Cli;
using Xunit;

namespace TransitTicketing.Tests;

public sealed class DeploymentMetadataTests
{
    private const string ContractAddress = "0x5FbDB2315678afecb367f032d93F642f64180aa3";

    [Theory]
    [InlineData("localhost", 31337)]
    [InlineData("sepolia", 11155111)]
    public void DeploymentReceiptProducesTheAndroidJsonFormat(string network, int chainId)
    {
        var receipt = new TransactionReceipt
        {
            ContractAddress = ContractAddress,
            BlockNumber = new HexBigInteger(42)
        };

        var metadata = DeploymentMetadata.FromReceipt(network, chainId, receipt);
        string json = metadata.ToJson();

        using var document = JsonDocument.Parse(json);
        var deployment = document.RootElement;
        Assert.Equal(4, deployment.EnumerateObject().Count());
        Assert.Equal(network, deployment.GetProperty("network").GetString());
        Assert.Equal(chainId, deployment.GetProperty("chainId").GetInt32());
        Assert.Equal(ContractAddress, deployment.GetProperty("address").GetString());
        Assert.Equal(42L, deployment.GetProperty("deployBlock").GetInt64());
        Assert.Equal(metadata, DeploymentMetadata.FromJson(json, network, chainId));
    }

    [Theory]
    [InlineData("sepolia", 31337, ContractAddress, 42L, "Expected metadata for localhost")]
    [InlineData("localhost", 11155111, ContractAddress, 42L, "Expected metadata for localhost")]
    [InlineData("localhost", 31337, null, 42L, "nonzero Ethereum address")]
    [InlineData("localhost", 31337, "bad-address", 42L, "nonzero Ethereum address")]
    [InlineData("localhost", 31337, "5FbDB2315678afecb367f032d93F642f64180aa3", 42L, "nonzero Ethereum address")]
    [InlineData("localhost", 31337, "0x0000000000000000000000000000000000000000", 42L, "nonzero Ethereum address")]
    [InlineData("localhost", 31337, ContractAddress, 0L, "positive deployBlock")]
    public void DeploymentCheckRejectsInvalidMetadata(
        string network, int chainId, string? address, long deployBlock, string expectedMessage)
    {
        string json = JsonSerializer.Serialize(new { network, chainId, address, deployBlock });

        var error = Assert.Throws<InvalidDataException>(() => DeploymentMetadata.FromJson(json, "localhost", 31337));
        Assert.Contains(expectedMessage, error.Message);
    }
}
