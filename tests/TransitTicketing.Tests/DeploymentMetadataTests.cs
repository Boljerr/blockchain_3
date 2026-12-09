using System.Text.Json;
using Nethereum.Hex.HexTypes;
using Nethereum.RPC.Eth.DTOs;
using TransitTicketing.Cli;
using Xunit;

namespace TransitTicketing.Tests;

public sealed class DeploymentMetadataTests
{
    [Fact]
    public void DeploymentReceiptProducesTheAndroidJsonFormat()
    {
        const string address = "0x5FbDB2315678afecb367f032d93F642f64180aa3";
        var receipt = new TransactionReceipt
        {
            ContractAddress = address,
            BlockNumber = new HexBigInteger(42)
        };

        var metadata = DeploymentMetadata.FromReceipt("localhost", 31337, receipt);

        using var document = JsonDocument.Parse(metadata.ToJson());
        var deployment = document.RootElement;
        Assert.Equal(4, deployment.EnumerateObject().Count());
        Assert.Equal("localhost", deployment.GetProperty("network").GetString());
        Assert.Equal(31337L, deployment.GetProperty("chainId").GetInt64());
        Assert.Equal(address, deployment.GetProperty("address").GetString());
        Assert.Equal(42L, deployment.GetProperty("deployBlock").GetInt64());
    }
}
