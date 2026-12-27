package de.oth.swgigbackend.order;

import de.oth.swgigbackend.cart.CartService;
import de.oth.swgigbackend.cart.GuestSessionAccess;
import de.oth.swgigbackend.cart.GuestSessionAccess.GuestSession;
import de.oth.swgigbackend.preparation.application.PreparationStationService;
import de.oth.swgigbackend.preparation.application.PreparationTicketService;
import de.oth.swgigbackend.preparation.domain.PreparationItem;
import jakarta.persistence.EntityManager;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

@Service
public class OrderService {
    private static final int MAX_EXTRAS_TEXT = 2000;

    private final OrderRepository orders;
    private final AmendmentRepository amendments;
    private final GuestSessionAccess guestSessionAccess;
    private final CartService cartService;
    private final PreparationTicketService tickets;
    private final PreparationStationService stations;
    private final EntityManager entityManager;

    public OrderService(OrderRepository orders, AmendmentRepository amendments, GuestSessionAccess guestSessionAccess,
                        CartService cartService, PreparationTicketService tickets, PreparationStationService stations,
                        EntityManager entityManager) {
        this.orders = orders;
        this.amendments = amendments;
        this.guestSessionAccess = guestSessionAccess;
        this.cartService = cartService;
        this.tickets = tickets;
        this.stations = stations;
        this.entityManager = entityManager;
    }

    public record Submission(OrderDtos.OrderView order, boolean created) {}

    @Transactional
    public Submission submit(String token, UUID submissionKey, String cartVersion) {
        return submit(guestSessionAccess.requireOpenSession(token), OrderSource.QR, submissionKey, cartVersion);
    }

    /**
     * Turns the table's cart into an order and hands it to the kitchen and bar in one transaction.
     * Either the order, its tickets and the emptied cart are all saved, or nothing changes.
     * For callers that already checked that the session is open: the guest method above and service staff (US20).
     */
    @Transactional
    public Submission submit(GuestSession session, OrderSource source, UUID submissionKey, String cartVersion) {
        // Submissions of one table wait for each other here. A retry that waited
        // therefore finds the order its first attempt created and returns it.
        cartService.lockCart(session.id());
        var existing = orders.findBySessionIdAndSubmissionKey(session.id(), submissionKey);
        if (existing.isPresent()) {
            // A key belongs to one cart. Returning its order for another cart would confirm
            // items the guest did not order and leave the new ones in the cart.
            if (!existing.get().cartVersion.equals(cartVersion)) {
                throw new ResponseStatusException(HttpStatus.UNPROCESSABLE_ENTITY,
                        "This submission key was already used for a different cart. Use a new key for this cart.");
            }
            return new Submission(view(existing.get()), false);
        }

        var checkout = cartService.checkOut(session.id(), cartVersion);
        var order = new CustomerOrder(session, submissionKey, source, Instant.now(), checkout.cart(),
                checkout.startedAt());
        sendToStations(order);
        // persist, not save: the order has its own ID, so save would try to merge it
        entityManager.persist(order);
        entityManager.flush();

        return new Submission(view(order), true);
    }

    @Transactional(readOnly = true)
    public OrderDtos.OrderView getOrder(String token, UUID orderId) {
        var session = guestSessionAccess.requireOpenSession(token);
        return orders.findByIdAndSessionId(orderId, session.id())
                .map(this::view)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Order not found."));
    }

    // For staff, who work with the orders of all tables.
    @Transactional(readOnly = true)
    public OrderDtos.OrderView getOrder(UUID orderId) {
        return orders.findById(orderId)
                .map(this::view)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND,
                        "Die Bestellung wurde nicht gefunden."));
    }

    // Newest first, no matter whether a guest or service staff placed the order.
    @Transactional(readOnly = true)
    public List<OrderDtos.OrderView> getOrders(String token) {
        return getOrders(guestSessionAccess.requireOpenSession(token).id());
    }

    @Transactional(readOnly = true)
    public List<OrderDtos.OrderView> getOrders(UUID sessionId) {
        return views(orders.findBySessionIdOrderBySubmittedAtDesc(sessionId));
    }

    private void sendToStations(CustomerOrder order) {
        var items = order.items.stream().map(OrderService::preparationItem).toList();
        Map<UUID, UUID> stationByItem;
        try {
            stationByItem = tickets.createForOrder(order.id, order.tableName, items);
        } catch (ResponseStatusException stationUnavailable) {
            throw unpreparable(order, stationUnavailable);
        }
        order.items.forEach(item -> item.stationId = stationByItem.get(item.id));
    }

    // Tells which items to remove when a station is paused or has no routing rule.
    // The names are also sent on their own because the staff pages show their own German message.
    private ResponseStatusException unpreparable(CustomerOrder order, ResponseStatusException cause) {
        var names = order.items.stream()
                .filter(item -> !canBePrepared(item.productId))
                .map(item -> item.productName)
                .distinct()
                .toList();
        var message = names.isEmpty()
                ? "Your order could not be sent to the kitchen or bar. Please try again."
                : String.join(", ", names) + " can't be prepared right now. Remove "
                        + (names.size() == 1 ? "it" : "them") + " from your cart or ask our staff.";
        var exception = new ResponseStatusException(HttpStatus.UNPROCESSABLE_ENTITY, message, cause);
        exception.getBody().setProperty("unavailableItems", names);
        return exception;
    }

    private boolean canBePrepared(UUID productId) {
        try {
            stations.resolveForOrder(productId);
            return true;
        } catch (ResponseStatusException unavailable) {
            return false;
        }
    }

    private static PreparationItem preparationItem(OrderItem item) {
        var extras = item.extras.stream()
                .map(extra -> extra.quantity() == 1 ? extra.name() : extra.quantity() + " × " + extra.name())
                .collect(Collectors.joining(", "));
        if (extras.length() > MAX_EXTRAS_TEXT) {
            extras = extras.substring(0, MAX_EXTRAS_TEXT - 1) + "…";
        }
        return new PreparationItem(item.id, item.productId, item.productName, item.quantity,
                extras.isEmpty() ? null : extras, item.note.isEmpty() ? null : item.note);
    }

    // The order as it applies now, including corrections by staff.
    OrderDtos.OrderView view(CustomerOrder order) {
        return views(List.of(order)).getFirst();
    }

    private List<OrderDtos.OrderView> views(List<CustomerOrder> found) {
        var appliedByOrder = amendments.findByOrderIds(found.stream().map(order -> order.id).toList()).stream()
                .filter(amendment -> amendment.status == OrderAmendment.Status.APPLIED)
                .collect(Collectors.groupingBy(amendment -> amendment.order.id));
        return found.stream()
                .map(order -> view(order, appliedByOrder.getOrDefault(order.id, List.of())))
                .toList();
    }

    private static OrderDtos.OrderView view(CustomerOrder order, List<OrderAmendment> applied) {
        // The latest change of an item is the one that counts.
        var changes = applied.stream()
                .flatMap(amendment -> amendment.changes.stream())
                .collect(Collectors.toMap(AmendmentChange::itemId, Function.identity(), (_, latest) -> latest));
        var items = order.items.stream()
                .map(item -> itemView(item, changes.get(item.id)))
                .filter(item -> item.quantity() > 0)
                .toList();
        var total = applied.isEmpty() ? order.total
                : items.stream().map(OrderDtos.ItemView::total).reduce(BigDecimal.ZERO, BigDecimal::add);
        return new OrderDtos.OrderView(order.id, order.tableName, order.source, order.submittedAt, items,
                total, order.currency);
    }

    private static OrderDtos.ItemView itemView(OrderItem item, AmendmentChange change) {
        var extras = item.extras.stream()
                .map(extra -> new OrderDtos.ExtraView(extra.extraId(), extra.name(),
                        extra.quantity(), extra.surcharge()))
                .toList();
        int quantity = change == null ? item.quantity : change.quantity();
        // Always at the price from the time of the order
        var total = change == null ? item.total : item.unitPrice.multiply(BigDecimal.valueOf(quantity));
        return new OrderDtos.ItemView(item.id, item.productId, item.productName, quantity,
                change == null ? item.note : change.note(), extras, item.unitPrice, total);
    }
}
