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

    public ServiceOrderService(ServiceDraftService drafts, OrderService orderService,
                               OrderNotificationService notifications, OrderReceiptRepository receipts) {
        this.drafts = drafts;
        this.orderService = orderService;
        this.notifications = notifications;
        this.receipts = receipts;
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
        var receipt = receipts.findById(submission.order().id()).orElse(null);
        return new Submission(view(submission.order(), receipt), submission.created());
    }

    @Transactional(readOnly = true)
    public List<ServiceOrderView> getOrders(UUID sessionId) {
        drafts.requireOpenTable(sessionId);
        var orders = orderService.getOrders(sessionId);
        var receiptByOrder = receipts.findAllById(orders.stream().map(OrderDtos.OrderView::id).toList()).stream()
                .collect(Collectors.toMap(receipt -> receipt.orderId, Function.identity()));
        return orders.stream().map(order -> view(order, receiptByOrder.get(order.id()))).toList();
    }

    private static ServiceOrderView view(OrderDtos.OrderView order, OrderReceipt receipt) {
        return new ServiceOrderView(order,
                receipt == null ? null : new OrderDtos.ReceiptView(receipt.email, receipt.status));
    }
}
