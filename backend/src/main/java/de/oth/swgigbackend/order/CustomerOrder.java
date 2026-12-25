package de.oth.swgigbackend.order;

import de.oth.swgigbackend.cart.CartDtos;
import de.oth.swgigbackend.cart.GuestSessionAccess.GuestSession;
import jakarta.persistence.CascadeType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.OneToMany;
import jakarta.persistence.OrderBy;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import org.hibernate.annotations.Immutable;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * A submitted order. Names and prices are copied from the menu at submission time,
 * so later menu changes never change what the table ordered. Corrections are kept apart as OrderAmendment (US21).
 */
@Entity
@Immutable
@Table(name = "customer_orders", uniqueConstraints = @UniqueConstraint(
        name = "uk_order_submission", columnNames = {"session_id", "submission_key"}))
class CustomerOrder {
    @Id
    UUID id;

    @Column(name = "session_id", nullable = false)
    UUID sessionId;

    // Chosen by the client per order attempt, so a retried request returns the same order.
    @Column(name = "submission_key", nullable = false)
    UUID submissionKey;

    // The cart version the guest confirmed. A retry has to send the same one.
    @Column(name = "cart_version", nullable = false, length = 64)
    String cartVersion;

    @Column(nullable = false, length = 120)
    String tableName;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    OrderSource source;

    @Column(nullable = false)
    Instant submittedAt;

    // When the table started filling the cart. Null for orders from before US33.
    @Column(name = "cart_started_at")
    Instant cartStartedAt;

    @Column(nullable = false, precision = 12, scale = 2)
    BigDecimal total;

    @Column(nullable = false, length = 3)
    String currency;

    @OneToMany(mappedBy = "order", cascade = CascadeType.ALL)
    @OrderBy("lineNumber")
    List<OrderItem> items = new ArrayList<>();

    protected CustomerOrder() {
    }

    CustomerOrder(GuestSession session, UUID submissionKey, OrderSource source, Instant submittedAt,
                  CartDtos.DraftView cart, Instant cartStartedAt) {
        this.id = UUID.randomUUID();
        this.sessionId = session.id();
        this.submissionKey = submissionKey;
        this.cartVersion = cart.version();
        this.tableName = session.tableName();
        this.source = source;
        this.submittedAt = submittedAt;
        this.cartStartedAt = cartStartedAt;
        this.total = cart.total();
        this.currency = cart.currency();
        for (var item : cart.items()) {
            items.add(new OrderItem(this, items.size() + 1, item));
        }
    }
}
