package de.oth.swgigbackend.feedback.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "feedback", indexes = {
        @Index(name = "idx_feedback_session", columnList = "session_id")
})
public class Feedback {
    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @NotNull
    @Column(name = "session_id", nullable = false)
    private UUID sessionId;

    // Snapshot for the manager search. Older rows from before US36 may not have it yet.
    @Size(max = 120)
    @Column(name = "table_name", length = 120)
    private String tableName;

    @Min(1)
    @Max(5)
    @Column(nullable = false)
    private int rating;

    @Size(max = 1000)
    @Column(length = 1000)
    private String text;

    @NotNull
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @NotNull
    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    @Column(nullable = false)
    private boolean deleted;

    @Version
    private long version;

    protected Feedback() {}

    public Feedback(UUID sessionId, String tableName, int rating, String text) {
        this.sessionId = sessionId;
        this.tableName = tableName;
        this.rating = rating;
        this.text = text;
        this.createdAt = Instant.now();
        this.updatedAt = createdAt;
        this.deleted = false;
    }

    public void change(int rating, String text) {
        this.rating = rating;
        this.text = text;
        this.updatedAt = Instant.now();
    }

    public void delete() {
        this.deleted = true;
        this.updatedAt = Instant.now();
    }

    public UUID getId() { return id; }
    public UUID getSessionId() { return sessionId; }
    public String getTableName() { return tableName; }
    public int getRating() { return rating; }
    public String getText() { return text; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getUpdatedAt() { return updatedAt; }
    public boolean isDeleted() { return deleted; }
}
