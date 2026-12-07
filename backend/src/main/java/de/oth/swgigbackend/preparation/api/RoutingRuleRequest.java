package de.oth.swgigbackend.preparation.api;

import de.oth.swgigbackend.preparation.domain.RoutingRule.TargetType;
import jakarta.validation.constraints.NotNull;

import java.util.UUID;

public record RoutingRuleRequest(@NotNull UUID stationId,
                                 @NotNull TargetType targetType,
                                 @NotNull UUID targetId,
                                 @NotNull Boolean active) {}
