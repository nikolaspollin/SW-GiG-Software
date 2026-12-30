package de.oth.swgigbackend.floor.api;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/** Data a manager sends to change a room; version is the one the editor saw. */
public record RoomUpdateRequest(@NotNull Long version,
                                @NotBlank @Size(max = 80) String name,
                                @Size(max = 255) String description,
                                @NotNull Boolean active) {}
