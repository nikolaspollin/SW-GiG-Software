package de.oth.swgigbackend.floor.api;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/** Data a manager enters to create or change a room. */
public record RoomRequest(@NotBlank @Size(max = 80) String name,
                          @Size(max = 255) String description,
                          @NotNull Boolean active) {}
