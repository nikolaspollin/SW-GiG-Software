package de.oth.swgigbackend.preparation.domain;

import jakarta.persistence.CollectionTable;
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
import java.util.UUID;

@Entity
@Table(name = "preparation_batches")
public class PreparationBatch {
    public enum Status { DRAFT, APPROVED, DISCARDED }

    @Embeddable
    public record Item(UUID ticketId, UUID itemId, int quantity, String tableName) {}

    @Embeddable
    public record Change(UUID staffId, String staffName, Instant changedAt, String action) {}

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;
    @Version
    private long version;
    private UUID stationId;
    private UUID productId;
    private String productName;
    private Instant createdAt;
    @Enumerated(EnumType.STRING)
    private Status status = Status.DRAFT;

    @ElementCollection
    @CollectionTable(name = "preparation_batch_items", joinColumns = @JoinColumn(name = "batch_id"))
    @OrderColumn(name = "item_index")
    @BatchSize(size = 20)
    private List<Item> items = new ArrayList<>();

    @ElementCollection
    @CollectionTable(name = "preparation_batch_changes", joinColumns = @JoinColumn(name = "batch_id"))
    @OrderColumn(name = "change_index")
    @BatchSize(size = 20)
    private List<Change> changes = new ArrayList<>();

    protected PreparationBatch() {}

    public PreparationBatch(UUID stationId, UUID productId, String productName, List<Item> items, Change creation) {
        this.stationId = stationId;
        this.productId = productId;
        this.productName = productName;
        this.createdAt = creation.changedAt();
        this.items.addAll(items);
        changes.add(creation);
    }

    public void edit(List<Item> selection, Change change) {
        items.clear();
        items.addAll(selection);
        changes.add(change);
    }

    public void approve(Change change) {
        status = Status.APPROVED;
        changes.add(change);
    }

    public void discard(Change change) {
        status = Status.DISCARDED;
        changes.add(change);
    }

    public void remove(Item item, Change change) {
        items.remove(item);
        if (items.isEmpty()) status = Status.DISCARDED;
        changes.add(change);
    }

    public UUID getId() { return id; }
    public long getVersion() { return version; }
    public UUID getStationId() { return stationId; }
    public UUID getProductId() { return productId; }
    public String getProductName() { return productName; }
    public Status getStatus() { return status; }
    public List<Item> getItems() { return List.copyOf(items); }
    public Change getLastChange() { return changes.getLast(); }
}
