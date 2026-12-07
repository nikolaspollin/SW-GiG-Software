package de.oth.swgigbackend.preparation.api;

import de.oth.swgigbackend.preparation.domain.PreparationStation.Type;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

public record PreparationStationRequest(@NotBlank @Size(max = 120) String name,
                                        @NotNull Type type,
                                        @NotNull Boolean active,
                                        @NotNull Boolean acceptingOrders,
                                        @NotNull @Positive Integer capacity) {}
