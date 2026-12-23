package de.oth.swgigbackend.order;

import de.oth.swgigbackend.order.AmendmentEvent.Action;
import jakarta.persistence.CollectionTable;
import jakarta.persistence.Column;
import jakarta.persistence.ElementCollection;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.OrderColumn;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import org.hibernate.annotations.BatchSize;

import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * A correction of a submitted order (US21). The order itself never changes:
 * what the table gets is the original order plus its applied amendments.
 */
@Entity
@Table(name = "order_amendments")
class OrderAmendment {
    // PENDING waits for the approval of every station that already started (US22).
    public enum Status { PENDING, APPLIED, REJECTED, CANCELLED }

    @Id
    UUID id;

    // Editing requires the version the editor saw, so staff don't overwrite each other.
    @Version
    Long version;

    // Not lazy: the fields of a lazy order are read without loading it and would be null.
    @ManyToOne(optional = false)
    @JoinColumn(name = "order_id", nullable = false)
    CustomerOrder order;

    @Column(nullable = false, length = 500)
    String reason;

    @Column(nullable = false)
    String author;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    Status status = Status.PENDING;

    @Column(nullable = false)
    Instant createdAt;

    @Column(nullable = false)
    Instant updatedAt;

    @ElementCollection
    @BatchSize(size = 50)
    @CollectionTable(name = "order_amendment_changes", joinColumns = @JoinColumn(name = "amendment_id"))
    @OrderColumn(name = "change_position")
    List<AmendmentChange> changes = new ArrayList<>();

    // Started tickets whose station agreed to the current changes
    @ElementCollection
    @BatchSize(size = 50)
    @CollectionTable(name = "order_amendment_approvals", joinColumns = @JoinColumn(name = "amendment_id"))
    @Column(name = "ticket_id", nullable = false)
    Set<UUID> approvedTickets = new HashSet<>();

    @ElementCollection
    @BatchSize(size = 50)
    @CollectionTable(name = "order_amendment_history", joinColumns = @JoinColumn(name = "amendment_id"))
    @OrderColumn(name = "event_position")
    List<AmendmentEvent> history = new ArrayList<>();

    protected OrderAmendment() {
    }

    OrderAmendment(CustomerOrder order, String author, String reason, List<AmendmentChange> changes) {
        this.id = UUID.randomUUID();
        this.order = order;
        this.author = author;
        this.reason = reason;
        this.changes.addAll(changes);
        log(Action.CREATED, author);
        this.createdAt = updatedAt;
    }

    void edit(String editor, String reason, List<AmendmentChange> changes) {
        this.reason = reason;
        this.changes.clear();
        this.changes.addAll(changes);
        approvedTickets.clear();
        log(Action.EDITED, editor);
    }

    void approve(UUID ticketId, String author) {
        approvedTickets.add(ticketId);
        log(Action.APPROVED, author);
    }

    void reject(String author, String rejectionReason) {
        status = Status.REJECTED;
        log(Action.REJECTED, author, rejectionReason);
    }

    void apply(String author) {
        status = Status.APPLIED;
        log(Action.APPLIED, author);
    }

    void cancel(String author) {
        status = Status.CANCELLED;
        log(Action.CANCELLED, author);
    }

    private void log(Action action, String author) {
        log(action, author, reason);
    }

    private void log(Action action, String author, String reason) {
        updatedAt = Instant.now();
        history.add(new AmendmentEvent(action, author, updatedAt, reason,
                changes.stream().map(AmendmentChange::describe).collect(Collectors.joining("\n"))));
    }
}
