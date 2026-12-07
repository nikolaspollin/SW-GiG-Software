package de.oth.swgigbackend.preparation.application;

import de.oth.swgigbackend.preparation.domain.PreparationTicket;
import de.oth.swgigbackend.preparation.persistence.PreparationStationRepository;
import de.oth.swgigbackend.preparation.persistence.PreparationTicketRepository;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Service
public class PreparationTicketService {
    public record SubmittedItem(UUID orderItemId, UUID productId, UUID categoryId) {}

    private final PreparationStationService routing;
    private final PreparationStationRepository stations;
    private final PreparationTicketRepository tickets;

    public PreparationTicketService(PreparationStationService routing, PreparationStationRepository stations,
                                    PreparationTicketRepository tickets) {
        this.routing = routing;
        this.stations = stations;
        this.tickets = tickets;
    }

    /** Saves the tickets inside the checkout transaction and returns the station per order item. */
    @Transactional(propagation = Propagation.MANDATORY)
    public Map<UUID, UUID> createForOrder(UUID orderId, List<SubmittedItem> items) {
        if (items.isEmpty()) throw new IllegalArgumentException("The order needs at least one item.");
        var assignments = new HashMap<UUID, UUID>();
        var itemsByStation = new HashMap<UUID, List<UUID>>();
        for (var item : items) {
            var stationId = routing.findStationForItem(item.productId(), item.categoryId());
            if (assignments.putIfAbsent(item.orderItemId(), stationId) != null) {
                throw new IllegalArgumentException("The order contains duplicate item IDs.");
            }
            itemsByStation.computeIfAbsent(stationId, ignored -> new ArrayList<>()).add(item.orderItemId());
        }

        var assignedStations = stations.findAllByIdForUpdate(itemsByStation.keySet());
        if (assignedStations.size() != itemsByStation.size()) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Eine zugeordnete Station fehlt.");
        }
        assignedStations.forEach(PreparationStationService::requireAcceptingOrders);
        for (var station : assignedStations) {
            tickets.save(new PreparationTicket(orderId, station, itemsByStation.get(station.getId())));
        }
        return Map.copyOf(assignments);
    }
}
