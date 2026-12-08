// SPDX-License-Identifier: MIT
pragma solidity 0.8.39;

contract TransitTicketing {
    enum TicketStatus {
        None,
        Purchased,
        Active,
        Refunded
    }

    enum DisplayStatus {
        None,
        Purchased,
        Active,
        Expired,
        Refunded
    }

    enum FineStatus {
        None,
        Issued,
        Paid,
        Cancelled
    }

    struct TicketType {
        string name;
        uint256 priceWei;
        uint32 validitySeconds;
        bool active;
    }

    struct Ticket {
        uint256 typeId;
        address owner;
        uint256 paidWei;
        uint64 purchasedAt;
        uint64 activatedAt;
        uint64 expiresAt;
        TicketStatus status;
        bool settled;
    }

    struct Fine {
        address passenger;
        address inspector;
        uint256 amountWei;
        uint64 issuedAt;
        FineStatus status;
    }

    error NotOperator();
    error InvalidInput();
    error UnknownTicketType();
    error TicketTypeInactive();
    error WrongPayment(uint256 expected, uint256 sent);
    error NotTicketOwner();
    error WrongTicketStatus(TicketStatus current);
    error RefundWindowClosed();
    error RefundWindowOpen();
    error AlreadySettled();
    error TransferFailed();
    error ReentrancyGuardReentrantCall();
    error NotInspector();
    error PassengerHasValidTicket();
    error NotFinedPassenger();
    error WrongFineStatus(FineStatus current);
    error InsufficientEarnings(uint256 available);

    event TicketTypeAdded(uint256 indexed typeId, string name, uint256 priceWei, uint32 validitySeconds);
    event TicketTypeUpdated(uint256 indexed typeId, bool active);
    event InspectorAdded(address indexed inspector);
    event InspectorRemoved(address indexed inspector);
    event FineAmountChanged(uint256 amountWei);
    event TicketPurchased(uint256 indexed ticketId, address indexed passenger, uint256 indexed typeId, uint256 paidWei);
    event TicketActivated(uint256 indexed ticketId, address indexed passenger, uint64 expiresAt);
    event TicketRefunded(uint256 indexed ticketId, address indexed passenger, uint256 amountWei);
    event TicketSettled(uint256 indexed ticketId, uint256 amountWei);
    event FineIssued(uint256 indexed fineId, address indexed passenger, address indexed inspector, uint256 amountWei);
    event FinePaid(uint256 indexed fineId, address indexed passenger, uint256 amountWei);
    event FineCancelled(uint256 indexed fineId);
    event Withdrawn(address indexed to, uint256 amountWei);

    address public immutable operator;
    uint32 public immutable refundWindow;
    uint256 public fineAmountWei;
    uint256 public refundableWei;
    uint256 public earnedWei;
    mapping(address => bool) public isInspector;
    mapping(address => uint64) public validUntil;

    TicketType[] private ticketTypes;
    Ticket[] private tickets;
    mapping(address => uint256[]) private ticketIdsByPassenger;
    Fine[] private fines;
    mapping(address => uint256[]) private fineIdsByPassenger;
    bool private transferring;

    modifier onlyOperator() {
        if (msg.sender != operator) revert NotOperator();
        _;
    }

    modifier nonReentrant() {
        if (transferring) revert ReentrancyGuardReentrantCall();
        transferring = true;
        _;
        transferring = false;
    }

    constructor(uint32 refundWindowSeconds) {
        if (refundWindowSeconds == 0) revert InvalidInput();
        operator = msg.sender;
        refundWindow = refundWindowSeconds;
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

    function buyTicket(uint256 typeId) external payable {
        TicketType storage ticketType = _ticketType(typeId);
        if (!ticketType.active) revert TicketTypeInactive();
        _requireExactPayment(ticketType.priceWei);

        uint256 ticketId = tickets.length;
        Ticket storage ticket = tickets.push();
        ticket.typeId = typeId;
        ticket.owner = msg.sender;
        ticket.paidWei = msg.value;
        ticket.purchasedAt = _blockTimestamp();
        ticket.status = TicketStatus.Purchased;

        ticketIdsByPassenger[msg.sender].push(ticketId);
        refundableWei += msg.value;
        emit TicketPurchased(ticketId, msg.sender, typeId, msg.value);
    }

    function activate(uint256 ticketId) external {
        Ticket storage ticket = _ownedPurchasedTicket(ticketId);

        uint64 activatedAt = _blockTimestamp();
        uint64 expiresAt = activatedAt + ticketTypes[ticket.typeId].validitySeconds;
        ticket.activatedAt = activatedAt;
        ticket.expiresAt = expiresAt;
        ticket.status = TicketStatus.Active;
        if (expiresAt > validUntil[msg.sender]) validUntil[msg.sender] = expiresAt;

        // A settled ticket can still be used. Its price has already been credited.
        if (!ticket.settled) _creditEarnings(ticket.paidWei);
        emit TicketActivated(ticketId, msg.sender, expiresAt);
    }

    function refund(uint256 ticketId) external nonReentrant {
        Ticket storage ticket = _ownedPurchasedTicket(ticketId);
        if (ticket.settled || _refundWindowClosed(ticket)) revert RefundWindowClosed();

        uint256 paidWei = ticket.paidWei;
        ticket.status = TicketStatus.Refunded;
        refundableWei -= paidWei;
        emit TicketRefunded(ticketId, msg.sender, paidWei);
        _transferToCaller(paidWei);
    }

    function settle(uint256 ticketId) external onlyOperator {
        Ticket storage ticket = _ticket(ticketId);
        _requirePurchased(ticket.status);
        if (ticket.settled) revert AlreadySettled();
        if (!_refundWindowClosed(ticket)) revert RefundWindowOpen();

        ticket.settled = true;
        _creditEarnings(ticket.paidWei);
        emit TicketSettled(ticketId, ticket.paidWei);
    }

    function ticketCount() external view returns (uint256) {
        return tickets.length;
    }

    function getTicket(uint256 ticketId)
        external
        view
        returns (
            uint256 typeId,
            address owner,
            uint256 paidWei,
            uint64 purchasedAt,
            uint64 activatedAt,
            uint64 expiresAt,
            TicketStatus status,
            bool settled
        )
    {
        Ticket storage ticket = _ticket(ticketId);
        return (
            ticket.typeId,
            ticket.owner,
            ticket.paidWei,
            ticket.purchasedAt,
            ticket.activatedAt,
            ticket.expiresAt,
            ticket.status,
            ticket.settled
        );
    }

    function ticketsOf(address passenger) external view returns (uint256[] memory) {
        return ticketIdsByPassenger[passenger];
    }

    function displayStatus(uint256 ticketId) external view returns (DisplayStatus) {
        Ticket storage ticket = _ticket(ticketId);
        if (ticket.status == TicketStatus.Active) {
            return block.timestamp <= ticket.expiresAt ? DisplayStatus.Active : DisplayStatus.Expired;
        }
        if (ticket.status == TicketStatus.Refunded) return DisplayStatus.Refunded;
        return DisplayStatus.Purchased;
    }

    function hasValidTicket(address passenger) public view returns (bool) {
        uint64 expiresAt = validUntil[passenger];
        return expiresAt != 0 && block.timestamp <= expiresAt;
    }

    function issueFine(address passenger) external {
        if (!isInspector[msg.sender]) revert NotInspector();
        uint256 amountWei = fineAmountWei;
        if (passenger == address(0) || amountWei == 0) revert InvalidInput();
        if (hasValidTicket(passenger)) revert PassengerHasValidTicket();

        uint256 fineId = fines.length;
        fines.push(Fine(passenger, msg.sender, amountWei, _blockTimestamp(), FineStatus.Issued));
        fineIdsByPassenger[passenger].push(fineId);
        emit FineIssued(fineId, passenger, msg.sender, amountWei);
    }

    function payFine(uint256 fineId) external payable {
        Fine storage fine = _fine(fineId);
        if (fine.passenger != msg.sender) revert NotFinedPassenger();
        _requireIssued(fine.status);
        _requireExactPayment(fine.amountWei);

        fine.status = FineStatus.Paid;
        earnedWei += msg.value;
        emit FinePaid(fineId, msg.sender, msg.value);
    }

    function cancelFine(uint256 fineId) external onlyOperator {
        Fine storage fine = _fine(fineId);
        _requireIssued(fine.status);

        fine.status = FineStatus.Cancelled;
        emit FineCancelled(fineId);
    }

    function fineCount() external view returns (uint256) {
        return fines.length;
    }

    function getFine(uint256 fineId)
        external
        view
        returns (address passenger, address inspector, uint256 amountWei, uint64 issuedAt, FineStatus status)
    {
        Fine storage fine = _fine(fineId);
        return (fine.passenger, fine.inspector, fine.amountWei, fine.issuedAt, fine.status);
    }

    function finesOf(address passenger) external view returns (uint256[] memory) {
        return fineIdsByPassenger[passenger];
    }

    function withdraw(uint256 amountWei) external nonReentrant onlyOperator {
        if (amountWei > earnedWei) revert InsufficientEarnings(earnedWei);

        earnedWei -= amountWei;
        emit Withdrawn(operator, amountWei);
        _transferToCaller(amountWei);
    }

    function _ticketType(uint256 typeId) private view returns (TicketType storage) {
        if (typeId >= ticketTypes.length) revert UnknownTicketType();
        return ticketTypes[typeId];
    }

    function _ticket(uint256 ticketId) private view returns (Ticket storage) {
        if (ticketId >= tickets.length) revert InvalidInput();
        return tickets[ticketId];
    }

    function _ownedPurchasedTicket(uint256 ticketId) private view returns (Ticket storage ticket) {
        ticket = _ticket(ticketId);
        if (ticket.owner != msg.sender) revert NotTicketOwner();
        _requirePurchased(ticket.status);
    }

    function _requirePurchased(TicketStatus status) private pure {
        if (status != TicketStatus.Purchased) revert WrongTicketStatus(status);
    }

    function _fine(uint256 fineId) private view returns (Fine storage) {
        if (fineId >= fines.length) revert InvalidInput();
        return fines[fineId];
    }

    function _requireIssued(FineStatus status) private pure {
        if (status != FineStatus.Issued) revert WrongFineStatus(status);
    }

    function _refundWindowClosed(Ticket storage ticket) private view returns (bool) {
        return block.timestamp >= uint256(ticket.purchasedAt) + refundWindow;
    }

    function _requireExactPayment(uint256 expected) private view {
        if (msg.value != expected) revert WrongPayment(expected, msg.value);
    }

    function _creditEarnings(uint256 paidWei) private {
        refundableWei -= paidWei;
        earnedWei += paidWei;
    }

    function _transferToCaller(uint256 amountWei) private {
        // Refund and withdrawal both hold the reentrancy guard during the transfer.
        // forge-lint: disable-next-line(reentrancy-eth)
        (bool sent,) = payable(msg.sender).call{value: amountWei}("");
        if (!sent) revert TransferFailed();
    }

    function _blockTimestamp() private view returns (uint64) {
        // A uint64 Unix timestamp spans more than 500 billion years.
        // forge-lint: disable-next-line(unsafe-typecast)
        return uint64(block.timestamp);
    }
}
