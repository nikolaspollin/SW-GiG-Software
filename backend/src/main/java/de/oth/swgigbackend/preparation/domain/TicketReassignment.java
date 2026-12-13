package de.oth.swgigbackend.preparation.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.UUID;

/** Records a manager's move of an existing preparation ticket. */
@Entity
@Table(name = "ticket_reassignments")
public class TicketReassignment {
    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(nullable = false)
    private UUID ticketId;

    @Column(nullable = false)
    private UUID fromStationId;

    @Column(nullable = false)
    private UUID toStationId;

    @Column(nullable = false)
    private String manager;

    @Column(nullable = false)
    private Instant movedAt;

    protected TicketReassignment() {}

    public TicketReassignment(UUID ticketId, UUID fromStationId, UUID toStationId, String manager) {
        this.ticketId = ticketId;
        this.fromStationId = fromStationId;
        this.toStationId = toStationId;
        this.manager = manager;
        this.movedAt = Instant.now();
    }

    public UUID getTicketId() { return ticketId; }
    public UUID getFromStationId() { return fromStationId; }
    public UUID getToStationId() { return toStationId; }
    public String getManager() { return manager; }
    public Instant getMovedAt() { return movedAt; }
}
