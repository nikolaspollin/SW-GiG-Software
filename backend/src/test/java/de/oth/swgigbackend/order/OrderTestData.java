package de.oth.swgigbackend.order;

import de.oth.swgigbackend.cart.CartDtos;
import de.oth.swgigbackend.cart.GuestSessionAccess.GuestSession;
import jakarta.persistence.EntityManager;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/** Creates stored orders and amendments for the report tests, including extras and past timestamps. */
public final class OrderTestData {
    private OrderTestData() {
    }

    public enum AmendmentState { PENDING, APPLIED, REJECTED, CANCELLED }

    public record ExtraLine(String name, int quantity) {}

    public record ItemLine(String productName, int quantity, List<ExtraLine> extras) {
    }

    public static ItemLine item(String productName, int quantity, ExtraLine... extras) {
        return new ItemLine(productName, quantity, List.of(extras));
    }

    public static ExtraLine extra(String name, int quantity) {
        return new ExtraLine(name, quantity);
    }

    public static UUID saveOrder(EntityManager entityManager, OrderSource source, String tableName, UUID sessionId,
                                 Instant cartStartedAt, Instant submittedAt, ItemLine... lines) {
        var items = new ArrayList<CartDtos.ItemView>();
        for (var line : lines) {
            var extras = line.extras().stream()
                    .map(extra -> new CartDtos.ExtraView(UUID.randomUUID(), extra.name(), extra.quantity(),
                            new BigDecimal("0.50")))
                    .toList();
            var total = new BigDecimal("10.00").multiply(BigDecimal.valueOf(line.quantity()));
            items.add(new CartDtos.ItemView(UUID.randomUUID(), UUID.randomUUID(), line.productName(),
                    line.quantity(), "", extras, List.of(), new BigDecimal("10.00"), total, List.of()));
        }
        var cart = new CartDtos.DraftView(UUID.randomUUID(), items, new BigDecimal("10.00"), "EUR", true, "v1");
        var order = new CustomerOrder(new GuestSession(sessionId, tableName), UUID.randomUUID(), source, submittedAt,
                cart, cartStartedAt);
        // Normally set when the order is sent to its stations; the report tests do not create tickets.
        order.items.forEach(item -> item.stationId = UUID.randomUUID());
        entityManager.persist(order);
        entityManager.flush();
        return order.id;
    }

    public static UUID saveAmendment(EntityManager entityManager, UUID orderId, AmendmentState state,
                                     Instant createdAt) {
        var order = entityManager.find(CustomerOrder.class, orderId);
        var item = order.items.getFirst();
        var change = new AmendmentChange(item.id, item.productName, item.quantity, item.note, item.quantity + 1,
                item.note);
        var amendment = new OrderAmendment(order, "Demo Service", "Test correction", List.of(change));
        switch (state) {
            case APPLIED -> amendment.apply("Demo Service");
            case REJECTED -> amendment.reject("Demo Kitchen", "Not possible");
            case CANCELLED -> amendment.cancel("Demo Service");
            case PENDING -> { }
        }
        // The tests need amendments in a past report period, so the timestamps are set directly.
        amendment.createdAt = createdAt;
        amendment.updatedAt = createdAt;
        entityManager.persist(amendment);
        entityManager.flush();
        return amendment.id;
    }

    public static void deleteAllOrders(EntityManager entityManager) {
        entityManager.createQuery("select a from OrderAmendment a", OrderAmendment.class).getResultList()
                .forEach(entityManager::remove);
        entityManager.createQuery("select o from CustomerOrder o", CustomerOrder.class).getResultList()
                .forEach(entityManager::remove);
        entityManager.flush();
    }
}
