package de.oth.swgigbackend.order;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.time.Instant;
import java.util.UUID;

public final class ClarificationDtos {
    private ClarificationDtos() {
    }

    public record SuggestionInput(@NotNull UUID itemId) {}

    public record SuggestionView(String question) {}

    public record CreateInput(@NotNull UUID itemId, @NotBlank @Size(max = 500) String question) {}

    // version is the one the editor saw. Edits of an outdated version are rejected.
    public record EditInput(@NotNull Long version, @NotBlank @Size(max = 500) String question) {}

    public record SendInput(@NotNull Long version) {}

    public record ReplyInput(@NotNull Long version, @NotBlank @Size(max = 500) String reply) {}

    public record ConfirmInput(@NotNull Long version) {}

    public record ClarificationView(UUID id, long version, UUID orderId, UUID sessionId, String tableName,
                                    UUID itemId, String productName, String note, String question,
                                    OrderClarification.Status status, String author, Instant createdAt,
                                    String sentBy, Instant sentAt, String reply, Instant repliedAt,
                                    String confirmedBy, Instant confirmedAt) {
        static ClarificationView from(OrderClarification clarification) {
            var order = clarification.order;
            return new ClarificationView(clarification.id, clarification.version, order.id, order.sessionId,
                    order.tableName, clarification.itemId, clarification.productName, clarification.note,
                    clarification.question, clarification.status, clarification.author, clarification.createdAt,
                    clarification.sentBy, clarification.sentAt, clarification.reply, clarification.repliedAt,
                    clarification.confirmedBy, clarification.confirmedAt);
        }
    }
}
