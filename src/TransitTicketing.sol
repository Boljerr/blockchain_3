// SPDX-License-Identifier: MIT
pragma solidity 0.8.39;

contract TransitTicketing {
    struct TicketType {
        string name;
        uint256 priceWei;
        uint32 validitySeconds;
        bool active;
    }

    error NotOperator();
    error InvalidInput();
    error UnknownTicketType();

    event TicketTypeAdded(uint256 indexed typeId, string name, uint256 priceWei, uint32 validitySeconds);
    event TicketTypeUpdated(uint256 indexed typeId, bool active);
    event InspectorAdded(address indexed inspector);
    event InspectorRemoved(address indexed inspector);
    event FineAmountChanged(uint256 amountWei);

    address public immutable operator;
    uint256 public fineAmountWei;
    mapping(address => bool) public isInspector;

    TicketType[] private ticketTypes;

    modifier onlyOperator() {
        if (msg.sender != operator) revert NotOperator();
        _;
    }

    constructor() {
        operator = msg.sender;
    }

    function addTicketType(string calldata name, uint256 priceWei, uint32 validitySeconds) external onlyOperator {
        if (priceWei == 0 || validitySeconds == 0) revert InvalidInput();

        uint256 typeId = ticketTypes.length;
        ticketTypes.push(TicketType(name, priceWei, validitySeconds, true));
        emit TicketTypeAdded(typeId, name, priceWei, validitySeconds);
    }

    function setTicketTypeActive(uint256 typeId, bool active) external onlyOperator {
        _ticketType(typeId).active = active;
        emit TicketTypeUpdated(typeId, active);
    }

    function ticketTypeCount() external view returns (uint256) {
        return ticketTypes.length;
    }

    function getTicketType(uint256 typeId)
        external
        view
        returns (string memory name, uint256 priceWei, uint32 validitySeconds, bool active)
    {
        TicketType storage ticketType = _ticketType(typeId);
        return (ticketType.name, ticketType.priceWei, ticketType.validitySeconds, ticketType.active);
    }

    function addInspector(address inspector) external onlyOperator {
        if (inspector == address(0)) revert InvalidInput();

        isInspector[inspector] = true;
        emit InspectorAdded(inspector);
    }

    function removeInspector(address inspector) external onlyOperator {
        if (inspector == address(0)) revert InvalidInput();

        isInspector[inspector] = false;
        emit InspectorRemoved(inspector);
    }

    function setFineAmount(uint256 amountWei) external onlyOperator {
        if (amountWei == 0) revert InvalidInput();

        fineAmountWei = amountWei;
        emit FineAmountChanged(amountWei);
    }

    function _ticketType(uint256 typeId) private view returns (TicketType storage) {
        if (typeId >= ticketTypes.length) revert UnknownTicketType();
        return ticketTypes[typeId];
    }
}
