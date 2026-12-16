using System.Numerics;
using Nethereum.Contracts;
using Nethereum.Hex.HexTypes;
using Nethereum.RPC.Eth.DTOs;
using Nethereum.Web3;

namespace TransitTicketing.Cli;

internal static class GasScenario
{
    internal static async Task RunAsync(
        (string Abi, string Bytecode) artifact, string network, int chainId,
        Web3 operatorWallet, Web3 inspectorWallet, Web3 passengerWallet)
    {
        string operatorAddress = operatorWallet.TransactionManager.Account.Address;
        string inspectorAddress = inspectorWallet.TransactionManager.Account.Address;
        string passengerAddress = passengerWallet.TransactionManager.Account.Address;
        if (string.Equals(operatorAddress, inspectorAddress, StringComparison.OrdinalIgnoreCase) ||
            string.Equals(operatorAddress, passengerAddress, StringComparison.OrdinalIgnoreCase) ||
            string.Equals(inspectorAddress, passengerAddress, StringComparison.OrdinalIgnoreCase))
        {
            throw new ArgumentException("Use different wallets for the operator, inspector and passenger.");
        }

        const uint refundWindowSeconds = 10 * 60;
        const uint ticketValiditySeconds = 5 * 60;
        BigInteger ticketPriceWei = Web3.Convert.ToWei(0.001m);
        BigInteger fineAmountWei = Web3.Convert.ToWei(0.01m);
        BigInteger noPayment = BigInteger.Zero;

        var transactions = new ConfirmedTransactions(chainId);
        var deployment = new DeployContractTransactionBuilder().BuildTransaction(
            artifact.Abi, artifact.Bytecode, operatorAddress, new object[] { refundWindowSeconds });
        var deployReceipt = await SendAsync(operatorWallet, "Deploy gas scenario", deployment);
        var metadata = DeploymentMetadata.FromReceipt(network, chainId, deployReceipt);
        Console.WriteLine($"Gas scenario on {network} (chain {chainId}), contract {metadata.Address}, block {metadata.DeployBlock}");
        var contract = operatorWallet.Eth.GetContract(artifact.Abi, metadata.Address);

        var setFine = contract.GetFunction("setFineAmount");
        var setFineTransaction = setFine.CreateTransactionInput(operatorAddress, fineAmountWei);
        await SendAsync(operatorWallet, "Set fine amount", setFineTransaction);

        var addInspector = contract.GetFunction("addInspector");
        var addInspectorTransaction = addInspector.CreateTransactionInput(operatorAddress, inspectorAddress);
        await SendAsync(operatorWallet, "Register inspector", addInspectorTransaction);

        // Ticket type, ticket, and fine IDs each start at zero on a fresh contract.
        const int ticketTypeId = 0;
        const int firstTicketId = 0;
        const int secondTicketId = 1;
        const int fineId = 0;

        Console.WriteLine("Operation | Gas used | Gas price (wei per gas) | Fee (wei) | Value sent (wei) | Transaction hash");
        await SendAndPrintGasAsync(operatorWallet, "Add ticket type", "addTicketType",
            noPayment, "Demo Single", ticketPriceWei, ticketValiditySeconds);
        await SendAndPrintGasAsync(passengerWallet, "First purchase", "buyTicket", ticketPriceWei, ticketTypeId);
        await SendAndPrintGasAsync(passengerWallet, "Second purchase", "buyTicket", ticketPriceWei, ticketTypeId);
        await SendAndPrintGasAsync(passengerWallet, "Refund second ticket", "refund", noPayment, secondTicketId);

        // Fine the passenger while their remaining ticket is still unactivated.
        await SendAndPrintGasAsync(inspectorWallet, "Issue fine", "issueFine", noPayment, passengerAddress);
        await SendAndPrintGasAsync(passengerWallet, "Pay fine", "payFine", fineAmountWei, fineId);
        await SendAndPrintGasAsync(passengerWallet, "Activate first ticket", "activate", noPayment, firstTicketId);

        BigInteger earningsWei = ticketPriceWei + fineAmountWei;
        await SendAndPrintGasAsync(operatorWallet, "Withdraw earnings", "withdraw", noPayment, earningsWei);

        async Task<TransactionReceipt> SendAsync(Web3 wallet, string operation, TransactionInput transaction)
        {
            using var timeout = new CancellationTokenSource(TimeSpan.FromMinutes(5));
            return await transactions.SendAsync(wallet, operation, transaction, timeout.Token);
        }

        async Task SendAndPrintGasAsync(
            Web3 wallet, string operation, string functionName, BigInteger paymentWei, params object[] arguments)
        {
            string senderAddress = wallet.TransactionManager.Account.Address;
            var function = contract.GetFunction(functionName);
            var transaction = function.CreateTransactionInput(
                senderAddress, null, new HexBigInteger(paymentWei), arguments);
            var receipt = await SendAsync(wallet, operation, transaction);
            if (receipt.GasUsed is null || receipt.EffectiveGasPrice is null)
                throw new InvalidOperationException($"Receipt {receipt.TransactionHash} is missing gas data.");

            var gasUsed = receipt.GasUsed.Value;
            var gasPriceWei = receipt.EffectiveGasPrice.Value;
            var feeWei = gasUsed * gasPriceWei;
            Console.WriteLine($"{operation} | {gasUsed} | {gasPriceWei} | {feeWei} | {paymentWei} | {receipt.TransactionHash}");
        }
    }
}
