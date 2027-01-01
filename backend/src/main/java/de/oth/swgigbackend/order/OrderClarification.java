package de.oth.swgigbackend.order;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import jakarta.persistence.Version;

import java.time.Instant;
import java.util.UUID;

/** A question to the guest about an unclear note (US23) and the reply (US24). It never changes the order itself. */
@Entity
@Table(name = "order_clarifications")
class OrderClarification {
    // Guests can edit their reply until staff confirm it.
    public enum Status { DRAFT, SENT, ANSWERED, CONFIRMED }

    @Id
    UUID id;

    // Only the version staff have seen can be edited or sent.
    @Version
    Long version;

    // Not lazy: the fields of a lazy order are read without loading it and would be null.
    @ManyToOne(optional = false)
    @JoinColumn(name = "order_id", nullable = false)
    CustomerOrder order;

    @Column(name = "order_item_id", nullable = false)
    UUID itemId;

    @Column(nullable = false)
    String productName;

    // The note the question is about. A correction can change the one of the order later.
    @Column(nullable = false, length = 500)
    String note;

    @Column(nullable = false, length = 500)
    String question;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    Status status = Status.DRAFT;

    @Column(nullable = false)
    String author;

    @Column(nullable = false)
    Instant createdAt;

    // Who approved the question, null for drafts
    String sentBy;

    Instant sentAt;

    @Column(length = 500)
    String reply;

    Instant repliedAt;

    // Who confirmed the reply
    String confirmedBy;

    Instant confirmedAt;

    protected OrderClarification() {
    }

    OrderClarification(CustomerOrder order, OrderDtos.ItemView item, String author, String question) {
        this.id = UUID.randomUUID();
        this.order = order;
        this.itemId = item.id();
        this.productName = item.name();
        this.note = item.note();
        this.question = question;
        this.author = author;
        this.createdAt = Instant.now();
    }

    void send(String sender) {
        status = Status.SENT;
        sentBy = sender;
        sentAt = Instant.now();
    }

    void reply(String text) {
        status = Status.ANSWERED;
        reply = text;
        repliedAt = Instant.now();
    }

    void confirm(String confirmer) {
        status = Status.CONFIRMED;
        confirmedBy = confirmer;
        confirmedAt = Instant.now();
    }
}
