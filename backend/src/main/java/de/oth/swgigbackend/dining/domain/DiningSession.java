package de.oth.swgigbackend.dining.domain;

import de.oth.swgigbackend.floor.domain.DiningTable;
import jakarta.persistence.Column;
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
import jakarta.persistence.Version;

import java.time.Instant;
import java.util.UUID;

/** One visit of guests at a table, from opening by the service staff until it is closed or cancelled. */
@Entity
@Table(name = "dining_sessions")
public class DiningSession {
    public enum Status { OPEN, CLOSED, CANCELLED }

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "table_id", nullable = false)
    private DiningTable table;

    @Column(nullable = false)
    private int guestCount;

    @Column(nullable = false)
    private Instant openedAt;

    private Instant endedAt;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private Status status = Status.OPEN;

    @Version
    private long version;

    protected DiningSession() {}

    public DiningSession(DiningTable table, int guestCount, Instant openedAt) {
        this.table = table;
        this.guestCount = guestCount;
        this.openedAt = openedAt;
    }

    public void changeGuestCount(int guestCount) {
        this.guestCount = guestCount;
    }

    public void end(Status status, Instant endedAt) {
        this.status = status;
        this.endedAt = endedAt;
    }

    public boolean isOpen() { return status == Status.OPEN; }

    public UUID getId() { return id; }
    public DiningTable getTable() { return table; }
    public int getGuestCount() { return guestCount; }
    public Instant getOpenedAt() { return openedAt; }
    public Instant getEndedAt() { return endedAt; }
    public Status getStatus() { return status; }
    public long getVersion() { return version; }
}
