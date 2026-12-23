package de.oth.swgigbackend.preparation.api;

import de.oth.swgigbackend.preparation.domain.PreparationStation;
import de.oth.swgigbackend.preparation.domain.PreparationStation.Type;

import java.util.List;
import java.util.UUID;

public record PreparationStationResponse(UUID id, String name, Type type, boolean active,
                                         boolean acceptingOrders, int capacity, long openTickets) {
    public record Details(PreparationStationResponse station, List<RoutingRuleResponse> routingRules,
                          List<UUID> staffIds) {}
    public record StaffOption(UUID id, String name, String email, Type type) {}

    public static PreparationStationResponse from(PreparationStation station, long openTickets) {
        return new PreparationStationResponse(station.getId(), station.getName(), station.getType(),
                station.isActive(), station.isAcceptingOrders(), station.getCapacity(), openTickets);
    }
}
