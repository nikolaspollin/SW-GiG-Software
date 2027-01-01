package de.oth.swgigbackend.order;

import de.oth.swgigbackend.cart.GuestSessionAccess;
import de.oth.swgigbackend.order.OrderClarification.Status;
import de.oth.swgigbackend.order.OrderDtos.GuestAmendmentView;
import de.oth.swgigbackend.order.OrderDtos.GuestClarificationView;
import de.oth.swgigbackend.order.OrderDtos.GuestOrderView;
import de.oth.swgigbackend.preparation.application.PreparationTicketService;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;
import java.util.UUID;
import java.util.stream.Collectors;

/** What guests see of their table's orders, and their replies to questions by staff (US24). */
@Service
public class GuestOrderService {
    private final GuestSessionAccess guestSessionAccess;
    private final OrderService orderService;
    private final OrderRepository orders;
    private final AmendmentRepository amendments;
    private final ClarificationRepository clarifications;
    private final PreparationTicketService tickets;

    public GuestOrderService(GuestSessionAccess guestSessionAccess, OrderService orderService, OrderRepository orders,
                             AmendmentRepository amendments, ClarificationRepository clarifications,
                             PreparationTicketService tickets) {
        this.guestSessionAccess = guestSessionAccess;
        this.orderService = orderService;
        this.orders = orders;
        this.amendments = amendments;
        this.clarifications = clarifications;
        this.tickets = tickets;
    }

    // Newest first, no matter whether a guest or service staff placed the order.
    @Transactional(readOnly = true)
    public List<GuestOrderView> getOrders(String token) {
        return views(orderService.getOrders(guestSessionAccess.requireOpenSession(token).id()));
    }

    @Transactional(readOnly = true)
    public GuestOrderView getOrder(String token, UUID orderId) {
        var session = guestSessionAccess.requireOpenSession(token);
        var order = orders.findByIdAndSessionId(orderId, session.id()).orElseThrow(() ->
                new ResponseStatusException(HttpStatus.NOT_FOUND, "Order not found."));
        return views(List.of(orderService.view(order))).getFirst();
    }

    // Sends or edits a reply. It never changes the order: staff read it and correct the order themselves.
    @Transactional
    public GuestClarificationView reply(String token, UUID id, ClarificationDtos.ReplyInput input) {
        var session = guestSessionAccess.requireOpenSession(token);
        var clarification = clarifications.findById(id)
                .filter(found -> found.order.sessionId.equals(session.id()) && found.status != Status.DRAFT)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Question not found."));
        if (clarification.status == Status.CONFIRMED) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "Our staff already confirmed your reply. Please ask them about further changes.");
        }
        if (!clarification.version.equals(input.version())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "Someone at your table already replied. Refresh to see the reply.");
        }
        clarification.reply(input.reply().strip());
        return GuestClarificationView.from(clarifications.saveAndFlush(clarification));
    }

    private List<GuestOrderView> views(List<OrderDtos.OrderView> found) {
        var orderIds = found.stream().map(OrderDtos.OrderView::id).toList();
        var amendmentsByOrder = amendments.findByOrderIds(orderIds).stream()
                .collect(Collectors.groupingBy(amendment -> amendment.order.id,
                        Collectors.mapping(GuestAmendmentView::from, Collectors.toList())));
        var clarificationsByOrder = clarifications.findByOrderIds(orderIds).stream()
                .filter(clarification -> clarification.status != Status.DRAFT)
                .collect(Collectors.groupingBy(clarification -> clarification.order.id,
                        Collectors.mapping(GuestClarificationView::from, Collectors.toList())));
        return found.stream()
                .map(order -> new GuestOrderView(order, tickets.orderStatus(order.id()),
                        amendmentsByOrder.getOrDefault(order.id(), List.of()),
                        clarificationsByOrder.getOrDefault(order.id(), List.of())))
                .toList();
    }
}
