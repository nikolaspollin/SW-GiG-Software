package de.oth.swgigbackend.menu.api.dto;

import de.oth.swgigbackend.menu.domain.ServingTimeWindow;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;

// Additional entity since updating the category itself is not allowed
// Instead the old biding needs to be deleted and a new one needs to be created
public record MenuCategoryUpdateRequest(@NotNull @Positive Integer displayOrder,
                                        @Valid ServingTimeWindow servingTimeWindow) {}
