package de.oth.swgigbackend.dining.domain;

import de.oth.swgigbackend.floor.domain.DiningTable;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import jakarta.persistence.Version;

import java.time.Instant;
import java.util.UUID;

/** Secret value behind the QR code of one visit at a table; guests use it to order for that table. */
@Entity
@Table(name = "table_access_tokens",
        uniqueConstraints = @UniqueConstraint(name = "uk_table_access_token_value", columnNames = "token_value"))
public class TableAccessToken {
    public enum State { ACTIVE, EXPIRED, REVOKED }

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "session_id", nullable = false)
    private DiningSession session;

    @Column(name = "token_value", nullable = false, length = 64)
    private String value;

    @Column(nullable = false)
    private Instant createdAt;

    private Instant revokedAt;

    @Version
    private long version;

    protected TableAccessToken() {}

    public TableAccessToken(DiningSession session, String value, Instant createdAt) {
        this.session = session;
        this.value = value;
        this.createdAt = createdAt;
    }

    public void revoke(Instant now) {
        revokedAt = now;
    }

    // The code expires with its visit, so a photo of it is useless once the guests have left.
    public State getState() {
        if (revokedAt != null) return State.REVOKED;
        if (!session.isOpen()) return State.EXPIRED;
        return State.ACTIVE;
    }

    public UUID getId() { return id; }
    public DiningSession getSession() { return session; }
    public DiningTable getTable() { return session.getTable(); }
    public String getValue() { return value; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getRevokedAt() { return revokedAt; }
}
