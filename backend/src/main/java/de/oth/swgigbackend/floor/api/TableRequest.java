package de.oth.swgigbackend.floor.api;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/** Data a manager enters to create or change a table of a room. */
public record TableRequest(@NotBlank @Size(max = 20) String label,
                           @NotNull @Min(1) @Max(20) Integer capacity,
                           @NotNull Boolean active) {}
