package de.oth.swgigbackend.dining.api;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;

/** New number of guests of an open session. */
public record SessionUpdateRequest(@NotNull @Min(1) @Max(20) Integer guestCount) {}
