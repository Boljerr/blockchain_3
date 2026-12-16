// SPDX-License-Identifier: MIT
pragma solidity 0.8.39;

import {TransitTicketing} from "../src/TransitTicketing.sol";

interface Vm {
    function deal(address account, uint256 balance) external;
    function expectEmit(address emitter) external;
    function expectRevert(bytes4 selector) external;
    function expectRevert(bytes calldata data) external;
    function prank(address sender) external;
    function startPrank(address sender) external;
    function stopPrank() external;
    function warp(uint256 timestamp) external;
}

contract TransitTicketingTest {
    Vm private constant VM = Vm(address(uint160(uint256(keccak256("hevm cheat code")))));
    address private constant INSPECTOR = address(0xBEEF);
    address private constant PASSENGER = address(0xA11CE);
    address private constant OTHER_PASSENGER = address(0xB0B);
    uint256 private constant SINGLE_PRICE = 0.001 ether;
    uint256 private constant FINE_AMOUNT = 0.01 ether;
    uint32 private constant SINGLE_VALIDITY = 90 minutes;
    uint32 private constant REFUND_WINDOW = 600;
    uint64 private constant PURCHASED_AT = 1_234;

    event InspectorAdded(address indexed inspector);
    event InspectorRemoved(address indexed inspector);
    event TicketPurchased(uint256 indexed ticketId, address indexed passenger, uint256 indexed typeId, uint256 paidWei);
    event TicketRefunded(uint256 indexed ticketId, address indexed passenger, uint256 amountWei);
    event FineIssued(uint256 indexed fineId, address indexed passenger, address indexed inspector, uint256 amountWei);
    event Withdrawn(address indexed to, uint256 amountWei);

    TransitTicketing private ticketing;

    receive() external payable {}

    function setUp() public {
        ticketing = new TransitTicketing(REFUND_WINDOW);
    }

    function testOperatorManagesCatalogAndFineAmount() public {
        assert(ticketing.operator() == address(this));
        assert(ticketing.refundWindow() == REFUND_WINDOW);
        ticketing.addTicketType("Single", SINGLE_PRICE, SINGLE_VALIDITY);
        ticketing.setFineAmount(FINE_AMOUNT);

        assert(ticketing.ticketTypeCount() == 1);
        assert(ticketing.fineAmountWei() == FINE_AMOUNT);
        (string memory name, uint256 priceWei, uint32 validitySeconds, bool active) = ticketing.getTicketType(0);
        assert(keccak256(bytes(name)) == keccak256("Single"));
        assert(priceWei == SINGLE_PRICE && validitySeconds == SINGLE_VALIDITY && active);

        ticketing.setTicketTypeActive(0, false);
        (,,, active) = ticketing.getTicketType(0);
        assert(!active);

        ticketing.setTicketTypeActive(0, true);
        (,,, active) = ticketing.getTicketType(0);
        assert(active);
    }

    function testInspectorChangesEmitIndexedAddresses() public {
        VM.expectEmit(address(ticketing));
        emit InspectorAdded(INSPECTOR);
        ticketing.addInspector(INSPECTOR);
        assert(ticketing.isInspector(INSPECTOR));

        VM.expectEmit(address(ticketing));
        emit InspectorRemoved(INSPECTOR);
        ticketing.removeInspector(INSPECTOR);
        assert(!ticketing.isInspector(INSPECTOR));

        VM.expectRevert(TransitTicketing.NotInspector.selector);
        VM.prank(INSPECTOR);
        ticketing.issueFine(PASSENGER);
        assert(ticketing.fineCount() == 0);
    }

    function testInspectorCannotChangeOperatorSettings() public {
        ticketing.addTicketType("Single", SINGLE_PRICE, SINGLE_VALIDITY);
        _configureFines();
        VM.startPrank(INSPECTOR);

        VM.expectRevert(TransitTicketing.NotOperator.selector);
        ticketing.addTicketType("Day Pass", 0.004 ether, 1 days);

        VM.expectRevert(TransitTicketing.NotOperator.selector);
        ticketing.setTicketTypeActive(0, false);

        VM.expectRevert(TransitTicketing.NotOperator.selector);
        ticketing.addInspector(OTHER_PASSENGER);

        VM.expectRevert(TransitTicketing.NotOperator.selector);
        ticketing.removeInspector(INSPECTOR);

        VM.expectRevert(TransitTicketing.NotOperator.selector);
        ticketing.setFineAmount(0.02 ether);

        VM.stopPrank();
        assert(ticketing.ticketTypeCount() == 1);
        (,,, bool active) = ticketing.getTicketType(0);
        assert(active);
        assert(!ticketing.isInspector(OTHER_PASSENGER));
        assert(ticketing.isInspector(INSPECTOR));
        assert(ticketing.fineAmountWei() == FINE_AMOUNT);
    }

    function testOperatorCannotSetZeroValues() public {
        ticketing.setFineAmount(FINE_AMOUNT);

        VM.expectRevert(TransitTicketing.InvalidInput.selector);
        ticketing.addTicketType("Single", 0, SINGLE_VALIDITY);

        VM.expectRevert(TransitTicketing.InvalidInput.selector);
        ticketing.addTicketType("Single", SINGLE_PRICE, 0);

        VM.expectRevert(TransitTicketing.InvalidInput.selector);
        ticketing.addInspector(address(0));

        VM.expectRevert(TransitTicketing.InvalidInput.selector);
        ticketing.removeInspector(address(0));

        VM.expectRevert(TransitTicketing.InvalidInput.selector);
        ticketing.setFineAmount(0);

        assert(ticketing.ticketTypeCount() == 0);
        assert(!ticketing.isInspector(address(0)));
        assert(ticketing.fineAmountWei() == FINE_AMOUNT);
    }

    function testDeploymentRequiresPositiveRefundWindow() public {
        VM.expectRevert(TransitTicketing.InvalidInput.selector);
        new TransitTicketing(0);
    }

    function testFirstPurchaseCreatesTicketZeroAndCreditsRefundableFunds() public {
        uint256 price = 0.004 ether;
        ticketing.addTicketType("Single", SINGLE_PRICE, SINGLE_VALIDITY);
        ticketing.addTicketType("Day Pass", price, 1 days);
        VM.deal(PASSENGER, 1 ether);
        VM.warp(PURCHASED_AT);

        VM.expectEmit(address(ticketing));
        emit TicketPurchased(0, PASSENGER, 1, price);
        VM.prank(PASSENGER);
        ticketing.buyTicket{value: price}(1);

        uint256[] memory ids = ticketing.ticketsOf(PASSENGER);
        assert(ticketing.ticketCount() == 1 && ids.length == 1 && ids[0] == 0);
        assert(ticketing.ticketsOf(OTHER_PASSENGER).length == 0);
        (uint256 typeId, address owner, uint256 paidWei, uint64 purchasedAt,,, TransitTicketing.TicketStatus status,) =
            ticketing.getTicket(0);
        assert(typeId == 1 && owner == PASSENGER && paidWei == price && purchasedAt == PURCHASED_AT);
        assert(status == TransitTicketing.TicketStatus.Purchased);
        assert(uint8(ticketing.displayStatus(0)) == 1);
        assert(PASSENGER.balance == 1 ether - price);
        _assertFunds(price, 0);
    }

    function testPurchaseRequiresAnActiveTypeAndExactPayment() public {
        ticketing.addTicketType("Single", SINGLE_PRICE, SINGLE_VALIDITY);
        ticketing.addTicketType("Day Pass", 0.004 ether, 1 days);
        ticketing.setTicketTypeActive(1, false);
        VM.deal(PASSENGER, 1 ether);
        VM.startPrank(PASSENGER);

        VM.expectRevert(TransitTicketing.UnknownTicketType.selector);
        ticketing.buyTicket{value: SINGLE_PRICE}(2);

        VM.expectRevert(TransitTicketing.TicketTypeInactive.selector);
        ticketing.buyTicket{value: 0.004 ether}(1);

        VM.expectRevert(abi.encodeWithSelector(TransitTicketing.WrongPayment.selector, SINGLE_PRICE, SINGLE_PRICE - 1));
        ticketing.buyTicket{value: SINGLE_PRICE - 1}(0);

        VM.expectRevert(abi.encodeWithSelector(TransitTicketing.WrongPayment.selector, SINGLE_PRICE, SINGLE_PRICE + 1));
        ticketing.buyTicket{value: SINGLE_PRICE + 1}(0);

        VM.stopPrank();
        assert(ticketing.ticketCount() == 0 && ticketing.ticketsOf(PASSENGER).length == 0);
        assert(PASSENGER.balance == 1 ether);
        _assertFunds(0, 0);
    }

    function testShorterTicketDoesNotReducePassengerValidity() public {
        _buySingle();
        uint256 dayPrice = 0.004 ether;
        ticketing.addTicketType("Day Pass", dayPrice, 1 days);
        VM.startPrank(PASSENGER);
        ticketing.buyTicket{value: dayPrice}(1);
        ticketing.activate(1);
        ticketing.activate(0);
        VM.stopPrank();

        VM.warp(PURCHASED_AT + SINGLE_VALIDITY + 1);
        assert(ticketing.displayStatus(0) == TransitTicketing.DisplayStatus.Expired);
        assert(ticketing.validUntil(PASSENGER) == PURCHASED_AT + 1 days);
        assert(ticketing.hasValidTicket(PASSENGER));
        _assertFunds(0, SINGLE_PRICE + dayPrice);
    }

    function testRefundDeadlineAndActivationAfterSettlement() public {
        _buySingle();
        VM.prank(PASSENGER);
        ticketing.buyTicket{value: SINGLE_PRICE}(0);

        uint64 deadline = PURCHASED_AT + REFUND_WINDOW;
        VM.warp(deadline - 1);
        VM.expectRevert(TransitTicketing.RefundWindowOpen.selector);
        ticketing.settle(1);

        VM.expectEmit(address(ticketing));
        emit TicketRefunded(0, PASSENGER, SINGLE_PRICE);
        VM.prank(PASSENGER);
        ticketing.refund(0);
        assert(PASSENGER.balance == 1 ether - SINGLE_PRICE);
        assert(ticketing.displayStatus(0) == TransitTicketing.DisplayStatus.Refunded);

        VM.warp(deadline);
        VM.expectRevert(TransitTicketing.RefundWindowClosed.selector);
        VM.prank(PASSENGER);
        ticketing.refund(1);
        VM.expectRevert(TransitTicketing.NotOperator.selector);
        VM.prank(PASSENGER);
        ticketing.settle(1);
        _assertFunds(SINGLE_PRICE, 0);

        ticketing.settle(1);
        (,,,,,,, bool settled) = ticketing.getTicket(1);
        assert(settled && ticketing.displayStatus(1) == TransitTicketing.DisplayStatus.Purchased);
        _assertFunds(0, SINGLE_PRICE);

        VM.prank(PASSENGER);
        ticketing.activate(1);
        assert(ticketing.hasValidTicket(PASSENGER));
        _assertFunds(0, SINGLE_PRICE);
    }

    function testOnlyTicketOwnerCanActivateOrRefund() public {
        _buySingle();

        VM.expectRevert(TransitTicketing.NotTicketOwner.selector);
        VM.prank(OTHER_PASSENGER);
        ticketing.activate(0);

        VM.expectRevert(TransitTicketing.NotTicketOwner.selector);
        VM.prank(OTHER_PASSENGER);
        ticketing.refund(0);

        assert(ticketing.displayStatus(0) == TransitTicketing.DisplayStatus.Purchased);
        assert(ticketing.validUntil(PASSENGER) == 0);
        assert(PASSENGER.balance == 1 ether - SINGLE_PRICE);
        _assertFunds(SINGLE_PRICE, 0);
    }

    function testRejectedRefundKeepsTheTicketAndRefundableFunds() public {
        address passenger = address(new RejectingWallet());
        ticketing.addTicketType("Single", SINGLE_PRICE, SINGLE_VALIDITY);
        VM.deal(passenger, 1 ether);
        VM.prank(passenger);
        ticketing.buyTicket{value: SINGLE_PRICE}(0);

        VM.expectRevert(TransitTicketing.TransferFailed.selector);
        VM.prank(passenger);
        ticketing.refund(0);

        assert(ticketing.displayStatus(0) == TransitTicketing.DisplayStatus.Purchased);
        assert(passenger.balance == 1 ether - SINGLE_PRICE);
        _assertFunds(SINGLE_PRICE, 0);
    }

    function testTicketIsValidThroughExpiryAndBlocksFines() public {
        _buySingle();
        _configureFines();
        assert(!ticketing.hasValidTicket(PASSENGER));

        uint64 activationTime = PURCHASED_AT + 20;
        VM.warp(activationTime);
        VM.prank(PASSENGER);
        ticketing.activate(0);
        (,,,, uint64 activatedAt, uint64 expiry,,) = ticketing.getTicket(0);
        assert(activatedAt == activationTime && expiry == activationTime + SINGLE_VALIDITY);
        assert(ticketing.validUntil(PASSENGER) == expiry);

        VM.warp(expiry);
        assert(ticketing.displayStatus(0) == TransitTicketing.DisplayStatus.Active);
        assert(ticketing.hasValidTicket(PASSENGER));
        VM.expectRevert(TransitTicketing.PassengerHasValidTicket.selector);
        VM.prank(INSPECTOR);
        ticketing.issueFine(PASSENGER);
        assert(ticketing.fineCount() == 0);

        VM.warp(expiry + 1);
        assert(ticketing.displayStatus(0) == TransitTicketing.DisplayStatus.Expired);
        assert(!ticketing.hasValidTicket(PASSENGER));
        VM.prank(INSPECTOR);
        ticketing.issueFine(PASSENGER);
        assert(ticketing.fineCount() == 1);
    }

    function testFineRequiresConfiguredAmountAndNonzeroPassenger() public {
        ticketing.addInspector(INSPECTOR);
        VM.expectRevert(TransitTicketing.InvalidInput.selector);
        VM.prank(INSPECTOR);
        ticketing.issueFine(PASSENGER);
        assert(ticketing.finesOf(PASSENGER).length == 0);

        ticketing.setFineAmount(FINE_AMOUNT);
        VM.expectRevert(TransitTicketing.InvalidInput.selector);
        VM.prank(INSPECTOR);
        ticketing.issueFine(address(0));

        assert(ticketing.fineCount() == 0);
        assert(ticketing.finesOf(address(0)).length == 0);
    }

    function testOnlyFinedPassengerCanPayTheAmountSetAtIssuance() public {
        _configureFines();
        VM.warp(PURCHASED_AT);
        VM.expectEmit(address(ticketing));
        emit FineIssued(0, PASSENGER, INSPECTOR, FINE_AMOUNT);
        VM.prank(INSPECTOR);
        ticketing.issueFine(PASSENGER);

        (address passenger, address inspector, uint256 amountWei, uint64 issuedAt, TransitTicketing.FineStatus status) =
            ticketing.getFine(0);
        assert(passenger == PASSENGER && inspector == INSPECTOR);
        assert(amountWei == FINE_AMOUNT && issuedAt == PURCHASED_AT && uint8(status) == 1);
        uint256[] memory ids = ticketing.finesOf(PASSENGER);
        assert(ids.length == 1 && ids[0] == 0);
        assert(ticketing.finesOf(OTHER_PASSENGER).length == 0);

        uint256 newAmount = 2 * FINE_AMOUNT;
        ticketing.setFineAmount(newAmount);
        VM.deal(OTHER_PASSENGER, FINE_AMOUNT);
        VM.expectRevert(TransitTicketing.NotFinedPassenger.selector);
        VM.prank(OTHER_PASSENGER);
        ticketing.payFine{value: FINE_AMOUNT}(0);

        VM.deal(PASSENGER, 1 ether);
        VM.expectRevert(abi.encodeWithSelector(TransitTicketing.WrongPayment.selector, FINE_AMOUNT, newAmount));
        VM.prank(PASSENGER);
        ticketing.payFine{value: newAmount}(0);
        _assertFunds(0, 0);

        VM.prank(PASSENGER);
        ticketing.payFine{value: FINE_AMOUNT}(0);
        (,,,, status) = ticketing.getFine(0);
        assert(uint8(status) == 2);
        assert(PASSENGER.balance == 1 ether - FINE_AMOUNT);

        VM.expectRevert(
            abi.encodeWithSelector(TransitTicketing.WrongFineStatus.selector, TransitTicketing.FineStatus.Paid)
        );
        ticketing.cancelFine(0);
        _assertFunds(0, FINE_AMOUNT);
    }

    function testOnlyOperatorCanCancelAndCancelledFineCannotBePaid() public {
        _configureFines();
        VM.prank(INSPECTOR);
        ticketing.issueFine(PASSENGER);

        VM.expectRevert(TransitTicketing.NotOperator.selector);
        VM.prank(INSPECTOR);
        ticketing.cancelFine(0);

        ticketing.cancelFine(0);
        (,,,, TransitTicketing.FineStatus status) = ticketing.getFine(0);
        assert(uint8(status) == 3);

        VM.deal(PASSENGER, FINE_AMOUNT);
        VM.expectRevert(
            abi.encodeWithSelector(TransitTicketing.WrongFineStatus.selector, TransitTicketing.FineStatus.Cancelled)
        );
        VM.prank(PASSENGER);
        ticketing.payFine{value: FINE_AMOUNT}(0);
        assert(PASSENGER.balance == FINE_AMOUNT);
        _assertFunds(0, 0);
    }

    function testOperatorWithdrawalPreservesRefundableMoney() public {
        _buySingle();
        VM.prank(PASSENGER);
        ticketing.buyTicket{value: SINGLE_PRICE}(0);
        VM.prank(PASSENGER);
        ticketing.activate(0);
        assert(ticketing.hasValidTicket(PASSENGER));
        _assertFunds(SINGLE_PRICE, SINGLE_PRICE);

        VM.expectRevert(TransitTicketing.NotOperator.selector);
        VM.prank(PASSENGER);
        ticketing.withdraw(SINGLE_PRICE);
        VM.expectRevert(abi.encodeWithSelector(TransitTicketing.InsufficientEarnings.selector, SINGLE_PRICE));
        ticketing.withdraw(SINGLE_PRICE + 1);
        _assertFunds(SINGLE_PRICE, SINGLE_PRICE);

        uint256 operatorBalance = address(this).balance;
        VM.expectEmit(address(ticketing));
        emit Withdrawn(address(this), SINGLE_PRICE);
        ticketing.withdraw(SINGLE_PRICE);
        assert(address(this).balance == operatorBalance + SINGLE_PRICE);
        _assertFunds(SINGLE_PRICE, 0);

        VM.prank(PASSENGER);
        ticketing.refund(1);
        assert(PASSENGER.balance == 1 ether - SINGLE_PRICE);
        _assertFunds(0, 0);
    }

    function testRejectedWithdrawalKeepsTheEarnings() public {
        address operator = address(new RejectingWallet());
        VM.startPrank(operator);
        ticketing = new TransitTicketing(REFUND_WINDOW);
        ticketing.addTicketType("Single", SINGLE_PRICE, SINGLE_VALIDITY);
        VM.stopPrank();

        VM.deal(PASSENGER, 1 ether);
        VM.startPrank(PASSENGER);
        ticketing.buyTicket{value: SINGLE_PRICE}(0);
        ticketing.activate(0);
        VM.stopPrank();

        VM.expectRevert(TransitTicketing.TransferFailed.selector);
        VM.prank(operator);
        ticketing.withdraw(SINGLE_PRICE);

        assert(operator.balance == 0);
        _assertFunds(0, SINGLE_PRICE);
    }

    function _configureFines() private {
        ticketing.setFineAmount(FINE_AMOUNT);
        ticketing.addInspector(INSPECTOR);
    }

    function _buySingle() private {
        ticketing.addTicketType("Single", SINGLE_PRICE, SINGLE_VALIDITY);
        VM.deal(PASSENGER, 1 ether);
        VM.warp(PURCHASED_AT);
        VM.prank(PASSENGER);
        ticketing.buyTicket{value: SINGLE_PRICE}(0);
    }

    function _assertFunds(uint256 refundable, uint256 earned) private view {
        assert(ticketing.refundableWei() == refundable);
        assert(ticketing.earnedWei() == earned);
        assert(address(ticketing).balance == refundable + earned);
    }
}

contract RejectingWallet {
    receive() external payable {
        revert();
    }
}
