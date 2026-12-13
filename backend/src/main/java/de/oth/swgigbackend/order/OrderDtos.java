package de.oth.swgigbackend.order;

import jakarta.validation.constraints.NotNull;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

public final class OrderDtos {
    private OrderDtos() {
    }

    // The client creates one key per order attempt and sends it again when retrying.
    public record SubmitInput(@NotNull UUID submissionKey) {}

    public record ExtraView(UUID extraId, String name, int quantity, BigDecimal surcharge) {}

    public record ItemView(UUID id, UUID productId, String name, int quantity, String note,
                           List<ExtraView> extras, BigDecimal unitPrice, BigDecimal total) {}

    public record OrderView(UUID id, String tableName, OrderSource source, Instant submittedAt,
                            List<ItemView> items, BigDecimal total, String currency) {}
}
