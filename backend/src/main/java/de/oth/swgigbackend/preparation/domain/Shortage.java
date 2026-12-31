package de.oth.swgigbackend.preparation.domain;

import jakarta.persistence.CollectionTable;
import jakarta.persistence.Column;
import jakarta.persistence.ElementCollection;
import jakarta.persistence.Embeddable;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.OrderColumn;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import org.hibernate.annotations.BatchSize;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

@Entity
@Table(name = "preparation_shortages")
@BatchSize(size = 20)
public class Shortage {
    public enum Status { OPEN, WITHDRAWN, RESUMED, CORRECTED }

    @Embeddable
    public record Item(UUID itemId, String productName, @Column(length = 2000) String extras,
                       @Column(length = 500) String note, int quantity, int remaining) {}

    public record View(UUID id, long version, UUID ticketId, String tableName, String stationName,
                       String reason, List<Item> items, String reportedBy, Instant reportedAt,
                       Status status, String decidedBy, Instant decidedAt) {}

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;
    @Version
    private long version;
    private UUID ticketId;
    private UUID orderId;
    private String tableName;
    private String stationName;
    @Column(length = 500)
    private String reason;
    private String reportedBy;
    private Instant reportedAt;
    @Enumerated(EnumType.STRING)
    private Status status = Status.OPEN;
    private String decidedBy;
    private Instant decidedAt;

    @ElementCollection
    @CollectionTable(name = "preparation_shortage_items", joinColumns = @JoinColumn(name = "shortage_id"))
    @OrderColumn(name = "item_index")
    @BatchSize(size = 20)
    private List<Item> items = new ArrayList<>();

    protected Shortage() {}

    public Shortage(PreparationTicket ticket, String reason, Set<UUID> itemIds, String actor) {
        ticketId = ticket.getId();
        orderId = ticket.getOrderId();
        tableName = ticket.getTableName();
        stationName = ticket.getStation().getName();
        reportedBy = actor;
        reportedAt = Instant.now();
        edit(ticket, reason, itemIds);
    }

    public void edit(PreparationTicket ticket, String reason, Set<UUID> itemIds) {
        var selected = ticket.getItems().stream().filter(i -> itemIds.contains(i.orderItemId())).toList();
        if (selected.isEmpty() || selected.size() != itemIds.size()) {
            throw new IllegalArgumentException("Bitte nur Positionen dieses Auftrags auswählen.");
        }
        this.reason = reason.strip();
        items.clear();
        for (var i : selected) {
            items.add(new Item(i.orderItemId(), i.productName(), i.extras(), i.note(), i.quantity(), i.quantity()));
        }
    }

    public List<Item> resolve(Map<UUID, Integer> remaining, String actor) {
        if (remaining.isEmpty()) {
            close(Status.RESUMED, actor);
            return List.of();
        }
        if (items.stream().filter(i -> remaining.containsKey(i.itemId())).count() != remaining.size()) {
            throw new IllegalArgumentException("Die Position gehört nicht zur Meldung.");
        }
        items.replaceAll(i -> {
            int amount = remaining.getOrDefault(i.itemId(), i.quantity());
            if (amount < 0 || amount > i.quantity()) {
                throw new IllegalArgumentException("Die Menge kann nur verringert werden.");
            }
            return new Item(i.itemId(), i.productName(), i.extras(), i.note(), i.quantity(), amount);
        });
        var reduced = items.stream().filter(i -> i.remaining() < i.quantity()).toList();
        if (reduced.isEmpty()) {
            throw new IllegalArgumentException("Bitte die Menge verringern oder unverändert fortsetzen.");
        }
        close(Status.CORRECTED, actor);
        return reduced;
    }

    public void withdraw(String actor) {
        close(Status.WITHDRAWN, actor);
    }

    private void close(Status status, String actor) {
        this.status = status;
        decidedBy = actor;
        decidedAt = Instant.now();
    }

    public UUID getId() { return id; }
    public long getVersion() { return version; }
    public String getReason() { return reason; }

    public View view() {
        return new View(id, version, ticketId, tableName, stationName, reason, List.copyOf(items),
                reportedBy, reportedAt, status, decidedBy, decidedAt);
    }
}
