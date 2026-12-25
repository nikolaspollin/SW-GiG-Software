package de.oth.swgigbackend.order;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public final class AmendmentDtos {
    private AmendmentDtos() {
    }

    // The new quantity and note of an item. Quantity 0 removes it, so a missing quantity must not count as 0.
    public record ChangeInput(@NotNull UUID itemId, @NotNull @Min(0) @Max(99) Integer quantity,
                              @Size(max = 500) String note) {}

    public record CreateInput(@NotBlank @Size(max = 500) String reason,
                              @NotEmpty @Size(max = 100) List<@NotNull @Valid ChangeInput> changes) {}

    // version is the one the editor saw. Edits of an outdated version are rejected.
    public record EditInput(@NotNull Long version, @NotBlank @Size(max = 500) String reason,
                            @NotEmpty @Size(max = 100) List<@NotNull @Valid ChangeInput> changes) {}

    public record ApprovalInput(@NotNull Long version) {}

    public record RejectionInput(@NotNull Long version, @NotBlank @Size(max = 500) String reason) {}

    // What a station has to decide. changes only describes the items of its ticket, one per line.
    public record StationAmendmentView(UUID id, long version, UUID ticketId, String author, String reason,
                                       String changes) {}

    public record AmendmentView(UUID id, long version, UUID orderId, UUID sessionId, String tableName,
                                OrderAmendment.Status status, String reason, String author, Instant createdAt,
                                List<AmendmentChange> changes, List<AmendmentEvent> history) {
        static AmendmentView from(OrderAmendment amendment) {
            var order = amendment.order;
            return new AmendmentView(amendment.id, amendment.version, order.id, order.sessionId, order.tableName,
                    amendment.status, amendment.reason, amendment.author, amendment.createdAt,
                    List.copyOf(amendment.changes), List.copyOf(amendment.history));
        }
    }
}
