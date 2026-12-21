package de.oth.swgigbackend.order;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.UUID;

/**
 * The email confirmation a guest asked for, and whether it was sent.
 * Kept apart from the order, so a failed email can never change the order itself.
 */
@Entity
@Table(name = "order_receipts")
class OrderReceipt {
    public enum Status { PENDING, SENT, FAILED }

    @Id
    @Column(name = "order_id")
    UUID orderId;

    @Column(nullable = false, length = 254)
    String email;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    Status status;

    // Why sending failed, e.g. "HTTP 401"
    String failure;

    @Column(nullable = false)
    Instant updatedAt;

    protected OrderReceipt() {
    }

    OrderReceipt(UUID orderId, String email) {
        this.orderId = orderId;
        this.email = email;
        this.status = Status.PENDING;
        this.updatedAt = Instant.now();
    }

    void finish(String failure) {
        this.status = failure == null ? Status.SENT : Status.FAILED;
        this.failure = failure;
        this.updatedAt = Instant.now();
    }
}
