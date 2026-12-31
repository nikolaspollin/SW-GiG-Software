package de.oth.swgigbackend.preparation.domain;

import jakarta.persistence.CollectionTable;
import jakarta.persistence.Column;
import jakarta.persistence.ElementCollection;
import jakarta.persistence.Embeddable;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.OneToOne;
import jakarta.persistence.OrderColumn;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import org.hibernate.annotations.BatchSize;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

/** Groups the items of one submitted order that a station can prepare together. */
@Entity
@Table(name = "preparation_tickets")
public class PreparationTicket {
    public enum Status { QUEUED, IN_PROGRESS, READY, DELIVERED, CANCELLED }

    public static class InvalidChange extends RuntimeException {
        public InvalidChange(String message) { super(message); }
    }

    /** New quantity and note of an item. Quantity 0 removes it. */
    public record ItemChange(int quantity, String note) {}

    public static final Set<Status> OPEN_STATUSES = Set.of(Status.QUEUED, Status.IN_PROGRESS, Status.READY);

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(nullable = false)
    private UUID orderId;

    @NotBlank
    @Column(length = 120)
    private String tableName;

    private Instant submittedAt;
    private boolean urgent;

    @Embeddable
    public record PriorityChange(boolean urgent, @Column(length = 500) String reason, String changedBy,
                                 Instant changedAt) {}

    @ElementCollection
    @CollectionTable(name = "ticket_priority_changes", joinColumns = @JoinColumn(name = "ticket_id"))
    @OrderColumn(name = "change_index")
    private List<PriorityChange> priorityChanges = new ArrayList<>();

    @Column(length = 500)
    private String cancellationReason;

    @OneToOne(fetch = FetchType.LAZY)
    private Shortage shortage;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "station_id", nullable = false)
    private PreparationStation station;

    @ElementCollection
    @BatchSize(size = 50)
    @CollectionTable(name = "preparation_ticket_items", joinColumns = @JoinColumn(name = "ticket_id"),
            uniqueConstraints = @UniqueConstraint(name = "uk_ticket_order_item", columnNames = "order_item_id"))
    @OrderColumn(name = "item_position")
    private List<@Valid PreparationItem> items = new ArrayList<>();

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private Status status = Status.QUEUED;

    protected PreparationTicket() {}

    public PreparationTicket(UUID orderId, String tableName, Instant submittedAt,
                             PreparationStation station, List<PreparationItem> items) {
        this.orderId = orderId;
        this.tableName = tableName.strip();
        this.submittedAt = submittedAt;
        this.station = station;
        this.items.addAll(items);
    }

    public boolean advanceTo(Status next) {
        if (status == next) return false;
        requireNoShortage();
        if ((status == Status.QUEUED && next == Status.IN_PROGRESS)
                || (status == Status.IN_PROGRESS && next == Status.READY)
                || (status == Status.READY && next == Status.DELIVERED)) {
            status = next;
            return true;
        }
        throw new InvalidChange("Dieser Statuswechsel ist nicht möglich.");
    }

    public void changePriority(boolean urgent, String reason, String actor) {
        if (status != Status.QUEUED && status != Status.IN_PROGRESS) {
            throw new InvalidChange("Die Priorität kann nicht mehr geändert werden.");
        }
        if (this.urgent == urgent) return;
        this.urgent = urgent;
        priorityChanges.add(new PriorityChange(urgent, reason == null ? null : reason.strip(), actor, Instant.now()));
    }

    public void cancel(String reason) {
        requireNoShortage();
        if (status != Status.QUEUED) {
            throw new InvalidChange("Nur wartende Aufträge können storniert werden.");
        }
        if (reason == null || reason.isBlank()) {
            throw new IllegalArgumentException("Bitte einen Stornogrund angeben.");
        }
        cancellationReason = reason.strip();
        status = Status.CANCELLED;
    }

    /**
     * Changes items by order item ID. Once the station has started, the caller needs its approval (US22).
     * Without any items left, the ticket is cancelled. A finished ticket with new work goes back to the station.
     */
    public void amendItems(Map<UUID, ItemChange> changes, String reason) {
        if (!OPEN_STATUSES.contains(status)) {
            throw new InvalidChange("Der Auftrag ist schon ausgeliefert oder storniert.");
        }
        var amended = new ArrayList<PreparationItem>();
        boolean newWork = false;
        for (var item : items) {
            var change = changes.get(item.orderItemId());
            if (change == null) {
                amended.add(item);
            } else if (change.quantity() > 0) {
                var note = change.note().isEmpty() ? null : change.note();
                newWork |= change.quantity() > item.quantity() || !Objects.equals(note, item.note());
                amended.add(new PreparationItem(item.orderItemId(), item.productId(), item.productName(),
                        change.quantity(), item.extras(), note));
            }
        }
        if (amended.isEmpty()) {
            cancellationReason = reason;
            status = Status.CANCELLED;
        } else {
            // A new list, so all rows are written again. Moving items up one by one would break uk_ticket_order_item.
            items = amended;
            if (status == Status.READY && newWork) status = Status.IN_PROGRESS;
        }
    }

    public void reassignTo(PreparationStation station) {
        requireNoShortage();
        this.station = station;
    }

    public void hold(Shortage report) {
        requireNoShortage();
        if (status != Status.QUEUED) throw new InvalidChange("Der Auftrag wartet nicht mehr.");
        shortage = report;
    }

    public void release() {
        shortage = null;
    }

    private void requireNoShortage() {
        if (shortage != null) throw new InvalidChange("Bitte zuerst die fehlende Zutat klären.");
    }

    public Long openMinutes() {
        if (submittedAt == null || !OPEN_STATUSES.contains(status)) return null;
        return Math.max(0, Duration.between(submittedAt, Instant.now()).toMinutes());
    }

    public Shortage getShortage() { return shortage; }
    public UUID getId() { return id; }
    public UUID getOrderId() { return orderId; }
    public PreparationStation getStation() { return station; }
    public String getTableName() { return tableName; }
    public Instant getSubmittedAt() { return submittedAt; }
    public boolean isUrgent() { return urgent; }
    public List<PriorityChange> getPriorityChanges() { return List.copyOf(priorityChanges); }
    public String getCancellationReason() { return cancellationReason; }
    public List<PreparationItem> getItems() { return List.copyOf(items); }
    public Status getStatus() { return status; }
}
