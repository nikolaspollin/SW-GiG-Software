package de.oth.swgigbackend.menu.api.dto;

import de.oth.swgigbackend.menu.domain.ServingTimeWindow;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;

import java.util.UUID;

public record MenuCategoryRequest(@NotNull UUID categoryId,
                                  @NotNull @Positive Integer displayOrder,
                                  @Valid ServingTimeWindow servingTimeWindow) {}
