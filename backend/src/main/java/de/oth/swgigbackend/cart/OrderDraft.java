package de.oth.swgigbackend.cart;

import jakarta.persistence.CascadeType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.OneToMany;
import jakarta.persistence.OrderBy;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import jakarta.persistence.Version;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

@Entity
@Table(name = "order_drafts", uniqueConstraints = @UniqueConstraint(columnNames = "session_id"))
class OrderDraft {
    @Id
    UUID id;

    @Column(name = "session_id", nullable = false, updatable = false)
    UUID sessionId;

    @Version
    long version;

    // When the current cart was started (its first change), used for the report's
    // draft-to-submission time (US33). Cleared at checkout for the next cart.
    // Null for carts saved before this column existed.
    @Column(name = "created_at")
    Instant createdAt;

    // Last change to the items. Null for carts saved before this column existed.
    @Column(name = "updated_at")
    Instant updatedAt;

    @OneToMany(mappedBy = "draft", cascade = CascadeType.ALL, orphanRemoval = true)
    @OrderBy("id")
    List<DraftItem> items = new ArrayList<>();

    protected OrderDraft() {
    }

    OrderDraft(UUID sessionId) {
        this.id = UUID.randomUUID();
        this.sessionId = sessionId;
    }

    void touch() {
        updatedAt = Instant.now();
        if (createdAt == null) {
            createdAt = updatedAt;
        }
    }
}
