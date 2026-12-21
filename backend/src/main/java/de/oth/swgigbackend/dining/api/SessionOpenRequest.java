package de.oth.swgigbackend.dining.api;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;

import java.util.UUID;

/** Data the service staff enters to seat guests at a table. */
public record SessionOpenRequest(@NotNull UUID tableId, @NotNull @Min(1) @Max(20) Integer guestCount) {}
