package de.oth.swgigbackend.extra.api;

import de.oth.swgigbackend.extra.domain.Extra;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

/** Extra data in the category and product API. The ID is absent when adding a new extra. */
public record ExtraDetails(UUID id,
                           @NotBlank @Size(max = 100) String name,
                           @NotNull @PositiveOrZero @Digits(integer = 10, fraction = 2) BigDecimal surcharge,
                           @NotNull @Min(1) @Max(Extra.MAXIMUM_QUANTITY) Integer maximumQuantity) {
    public static ExtraDetails from(Extra extra) {
        var values = extra.values();
        return new ExtraDetails(values.id(), values.name(), values.surcharge(), values.maximumQuantity());
    }

    public static List<Extra.Values> toDomainList(List<ExtraDetails> details) {
        return details == null ? null : details.stream().map(ExtraDetails::toDomain).toList();
    }

    // Convert to Extra.Values so the API DTO and its validation stay at the API boundary.
    private Extra.Values toDomain() {
        return new Extra.Values(id, name, surcharge, maximumQuantity);
    }
}
