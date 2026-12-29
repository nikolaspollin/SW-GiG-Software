package de.oth.swgigbackend.order;

import de.oth.swgigbackend.cart.GuestSessionAccess.GuestSession;
import de.oth.swgigbackend.cart.ServiceDraftService;
import de.oth.swgigbackend.order.OrderDtos.ServiceOrderView;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

/** Orders that service staff place for a table, with the same rules as orders by its guests. */
@Service
public class ServiceOrderService {
    private final ServiceDraftService drafts;
    private final OrderService orderService;
    private final OrderNotificationService notifications;
    private final OrderReceiptRepository receipts;
    private final AmendmentRepository amendments;
    private final ClarificationRepository clarifications;

    public ServiceOrderService(ServiceDraftService drafts, OrderService orderService,
                               OrderNotificationService notifications, OrderReceiptRepository receipts,
                               AmendmentRepository amendments, ClarificationRepository clarifications) {
        this.drafts = drafts;
        this.orderService = orderService;
        this.notifications = notifications;
        this.receipts = receipts;
        this.amendments = amendments;
        this.clarifications = clarifications;
    }

    public record Submission(ServiceOrderView order, boolean created) {}

    @Transactional
    public Submission submit(UUID sessionId, OrderDtos.ServiceSubmitInput input) {
        var table = drafts.requireOpenTable(sessionId);
        var submission = orderService.submit(new GuestSession(table.sessionId(), table.tableName()),
                OrderSource.SERVICE, input.submissionKey(), input.cartVersion());

        // A retry returns the existing order and must not send a second email.
        if (submission.created() && input.receiptEmail() != null) {
            notifications.requestConfirmation(submission.order(), input.receiptEmail());
        }
        return new Submission(views(List.of(submission.order())).getFirst(), submission.created());
    }

    @Transactional(readOnly = true)
    public List<ServiceOrderView> getOrders(UUID sessionId) {
        drafts.requireOpenTable(sessionId);
        return views(orderService.getOrders(sessionId));
    }

    private List<ServiceOrderView> views(List<OrderDtos.OrderView> orders) {
        var orderIds = orders.stream().map(OrderDtos.OrderView::id).toList();
        var receiptByOrder = receipts.findAllById(orderIds).stream()
                .collect(Collectors.toMap(receipt -> receipt.orderId, Function.identity()));
        var amendmentsByOrder = amendments.findByOrderIds(orderIds).stream()
                .map(AmendmentDtos.AmendmentView::from)
                .collect(Collectors.groupingBy(AmendmentDtos.AmendmentView::orderId));
        var clarificationsByOrder = clarifications.findByOrderIds(orderIds).stream()
                .map(ClarificationDtos.ClarificationView::from)
                .collect(Collectors.groupingBy(ClarificationDtos.ClarificationView::orderId));
        return orders.stream()
                .map(order -> new ServiceOrderView(order, view(receiptByOrder.get(order.id())),
                        amendmentsByOrder.getOrDefault(order.id(), List.of()),
                        clarificationsByOrder.getOrDefault(order.id(), List.of())))
                .toList();
    }

    private static OrderDtos.ReceiptView view(OrderReceipt receipt) {
        return receipt == null ? null : new OrderDtos.ReceiptView(receipt.email, receipt.status);
    }
}
