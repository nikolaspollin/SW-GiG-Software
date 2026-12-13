package de.oth.swgigbackend.preparation.api;

import de.oth.swgigbackend.preparation.domain.RoutingRule;
import de.oth.swgigbackend.preparation.domain.RoutingRule.TargetType;

import java.util.UUID;

public record RoutingRuleResponse(UUID id, UUID stationId, TargetType targetType, UUID targetId, boolean active) {
    public record ProductOption(UUID id, String label, boolean archived) {}

    public static RoutingRuleResponse from(RoutingRule rule) {
        return new RoutingRuleResponse(rule.getId(), rule.getStation().getId(),
                rule.getTargetType(), rule.getTargetId(), rule.isActive());
    }
}
