// SPDX-License-Identifier: MIT
pragma solidity 0.8.39;

import {TransitTicketing} from "../src/TransitTicketing.sol";

interface Vm {
    function expectEmit(address emitter) external;
    function expectRevert(bytes4 selector) external;
    function prank(address sender) external;
}

contract TransitTicketingTest {
    Vm private constant VM = Vm(address(uint160(uint256(keccak256("hevm cheat code")))));
    address private constant INSPECTOR = address(0xBEEF);
    address private constant OTHER_INSPECTOR = address(0xCAFE);

    event InspectorAdded(address indexed inspector);
    event InspectorRemoved(address indexed inspector);

    TransitTicketing private ticketing;

    function setUp() public {
        ticketing = new TransitTicketing();
    }

    function testDeployerIsOperator() public view {
        assert(ticketing.operator() == address(this));
    }

    function testFirstTicketTypeStartsActiveAtIdZero() public {
        ticketing.addTicketType("Single", 0.001 ether, 90 minutes);

        assert(ticketing.ticketTypeCount() == 1);
        (string memory name, uint256 priceWei, uint32 validitySeconds, bool active) = ticketing.getTicketType(0);
        assert(keccak256(bytes(name)) == keccak256("Single"));
        assert(priceWei == 0.001 ether);
        assert(validitySeconds == 90 minutes);
        assert(active);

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
    }

    function testOperatorSetsFineAmount() public {
        ticketing.setFineAmount(0.01 ether);
        assert(ticketing.fineAmountWei() == 0.01 ether);
    }

    function testInspectorCannotChangeOperatorSettings() public {
        ticketing.addTicketType("Single", 0.001 ether, 90 minutes);
        ticketing.addInspector(INSPECTOR);
        ticketing.setFineAmount(0.01 ether);

        VM.expectRevert(TransitTicketing.NotOperator.selector);
        VM.prank(INSPECTOR);
        ticketing.addTicketType("Day Pass", 0.004 ether, 1 days);

        VM.expectRevert(TransitTicketing.NotOperator.selector);
        VM.prank(INSPECTOR);
        ticketing.setTicketTypeActive(0, false);

        VM.expectRevert(TransitTicketing.NotOperator.selector);
        VM.prank(INSPECTOR);
        ticketing.addInspector(OTHER_INSPECTOR);

        VM.expectRevert(TransitTicketing.NotOperator.selector);
        VM.prank(INSPECTOR);
        ticketing.removeInspector(INSPECTOR);

        VM.expectRevert(TransitTicketing.NotOperator.selector);
        VM.prank(INSPECTOR);
        ticketing.setFineAmount(0.02 ether);

        assert(ticketing.ticketTypeCount() == 1);
        (,,, bool active) = ticketing.getTicketType(0);
        assert(active);
        assert(!ticketing.isInspector(OTHER_INSPECTOR));
        assert(ticketing.isInspector(INSPECTOR));
        assert(ticketing.fineAmountWei() == 0.01 ether);
    }

    function testRejectsZeroSettings() public {
        VM.expectRevert(TransitTicketing.InvalidInput.selector);
        ticketing.addTicketType("Single", 0, 90 minutes);

        VM.expectRevert(TransitTicketing.InvalidInput.selector);
        ticketing.addTicketType("Single", 0.001 ether, 0);

        VM.expectRevert(TransitTicketing.InvalidInput.selector);
        ticketing.addInspector(address(0));

        VM.expectRevert(TransitTicketing.InvalidInput.selector);
        ticketing.removeInspector(address(0));

        VM.expectRevert(TransitTicketing.InvalidInput.selector);
        ticketing.setFineAmount(0);

        assert(ticketing.ticketTypeCount() == 0);
        assert(!ticketing.isInspector(address(0)));
        assert(ticketing.fineAmountWei() == 0);
    }

    function testRejectsUnknownTicketType() public {
        VM.expectRevert(TransitTicketing.UnknownTicketType.selector);
        ticketing.getTicketType(0);

        VM.expectRevert(TransitTicketing.UnknownTicketType.selector);
        ticketing.setTicketTypeActive(0, false);
    }
}
