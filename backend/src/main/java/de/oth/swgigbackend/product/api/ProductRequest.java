package de.oth.swgigbackend.product.api;

import de.oth.swgigbackend.extra.api.ExtraDetails;
import de.oth.swgigbackend.menu.domain.LifecycleStatus;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.util.List;
import java.util.Set;
import java.util.UUID;

public record ProductRequest(@NotBlank @Size(max = 255) String name,
                             @Size(max = 1000) String description,
                             @NotNull @PositiveOrZero @Digits(integer = 10, fraction = 2) BigDecimal price,
                             @NotNull LifecycleStatus lifecycleStatus,
                             @NotNull Boolean available,
                             @NotNull UUID categoryId,
                             Set<@NotNull UUID> allergenIds,
                             List<@NotNull @Valid ExtraDetails> extras) {
    public record Availability(@NotNull Boolean available) {}
}
