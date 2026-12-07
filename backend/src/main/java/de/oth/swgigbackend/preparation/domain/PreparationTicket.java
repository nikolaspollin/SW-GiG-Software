package de.oth.swgigbackend.preparation.domain;

import jakarta.persistence.CollectionTable;
import jakarta.persistence.Column;
import jakarta.persistence.ElementCollection;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;

import java.util.Collection;
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;

/** Groups the items of one submitted order that a station can prepare together. */
@Entity
@Table(name = "preparation_tickets")
public class PreparationTicket {
    public enum Status { QUEUED, IN_PROGRESS, READY, DELIVERED, CANCELLED }

    public static final Set<Status> OPEN_STATUSES = Set.of(Status.QUEUED, Status.IN_PROGRESS, Status.READY);

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(nullable = false)
    private UUID orderId;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "station_id", nullable = false)
    private PreparationStation station;

    @ElementCollection
    @CollectionTable(name = "preparation_ticket_items", joinColumns = @JoinColumn(name = "ticket_id"),
            uniqueConstraints = @UniqueConstraint(name = "uk_ticket_order_item", columnNames = "order_item_id"))
    @Column(name = "order_item_id", nullable = false)
    private Set<UUID> orderItemIds = new HashSet<>();

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private Status status = Status.QUEUED;

    protected PreparationTicket() {}

    public PreparationTicket(UUID orderId, PreparationStation station, Collection<UUID> orderItemIds) {
        this.orderId = orderId;
        this.station = station;
        this.orderItemIds.addAll(orderItemIds);
    }

    public void reassignTo(PreparationStation station) {
        this.station = station;
    }

    public UUID getId() { return id; }
    public UUID getOrderId() { return orderId; }
    public PreparationStation getStation() { return station; }
    public Set<UUID> getOrderItemIds() { return Set.copyOf(orderItemIds); }
    public Status getStatus() { return status; }
}
