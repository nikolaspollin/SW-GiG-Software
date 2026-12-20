package de.oth.swgigbackend.cart;

import java.time.Instant;
import java.util.UUID;

public final class ServiceDraftDtos {
    private ServiceDraftDtos() {
    }

    // servings is 0 and updatedAt null while the table has no draft items.
    public record TableView(UUID sessionId, String tableName, int servings, Instant updatedAt) {}

    public record TableDraftView(UUID sessionId, String tableName, CartDtos.DraftView draft) {}
}
