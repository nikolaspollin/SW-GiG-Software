package de.oth.swgigbackend.preparation.application;

import de.oth.swgigbackend.preparation.api.PreparationStationResponse;
import de.oth.swgigbackend.preparation.api.PreparationTicketResponse;
import de.oth.swgigbackend.preparation.domain.PreparationItem;
import de.oth.swgigbackend.preparation.domain.PreparationStation;
import de.oth.swgigbackend.preparation.domain.PreparationStation.Type;
import de.oth.swgigbackend.preparation.domain.PreparationTicket;
import de.oth.swgigbackend.preparation.domain.PreparationTicket.Status;
import de.oth.swgigbackend.preparation.domain.TicketReassignment;
import de.oth.swgigbackend.preparation.persistence.PreparationStationRepository;
import de.oth.swgigbackend.preparation.persistence.PreparationTicketRepository;
import de.oth.swgigbackend.preparation.persistence.TicketReassignmentRepository;
import de.oth.swgigbackend.security.StaffUserDetails;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.web.PagedModel;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** Splits an order into station tickets and handles changes to existing work. */
@Service
public class PreparationTicketService {
    private final PreparationStationService routing;
    private final PreparationStationRepository stations;
    private final PreparationTicketRepository tickets;
    private final TicketReassignmentRepository reassignments;
    private final ApplicationEventPublisher events;

    public PreparationTicketService(PreparationStationService routing, PreparationStationRepository stations,
                                    PreparationTicketRepository tickets, TicketReassignmentRepository reassignments,
                                    ApplicationEventPublisher events) {
        this.routing = routing;
        this.stations = stations;
        this.tickets = tickets;
        this.reassignments = reassignments;
        this.events = events;
    }

    /** Saves the tickets inside the checkout transaction and returns the station per order item. */
    @Transactional(propagation = Propagation.MANDATORY)
    public Map<UUID, UUID> createForOrder(UUID orderId, String tableName, List<PreparationItem> items) {
        if (items.isEmpty()) throw new IllegalArgumentException("The order needs at least one item.");
        var submittedAt = Instant.now();
        var assignments = new HashMap<UUID, UUID>();
        var itemsByStation = new HashMap<UUID, List<PreparationItem>>();
        for (var item : items) {
            var stationId = routing.findStationForItem(item.productId());
            if (assignments.putIfAbsent(item.orderItemId(), stationId) != null) {
                throw new IllegalArgumentException("The order contains duplicate item IDs.");
            }
            itemsByStation.computeIfAbsent(stationId, ignored -> new ArrayList<>()).add(item);
        }

        var assignedStations = stations.findAllByIdForUpdate(itemsByStation.keySet());
        if (assignedStations.size() != itemsByStation.size()) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Eine zugeordnete Station fehlt.");
        }
        assignedStations.forEach(PreparationStationService::requireAcceptingOrders);
        for (var station : assignedStations) {
            tickets.save(new PreparationTicket(orderId, tableName, submittedAt, station,
                    itemsByStation.get(station.getId())));
        }
        return Map.copyOf(assignments);
    }

    /** Keeps stations from starting or finishing the order until the caller's transaction ends (US21). */
    @Transactional(propagation = Propagation.MANDATORY)
    public List<PreparationTicket> lockForOrder(UUID orderId) {
        return tickets.findByOrderIdForUpdate(orderId);
    }

    @Transactional(readOnly = true)
    public List<PreparationStation> listStations(Set<Type> permittedTypes) {
        return stations.findAll(Sort.by("name", "id")).stream()
                .filter(station -> permittedTypes.contains(station.getType())).toList();
    }

    public Set<UUID> assignedStationIds(StaffUserDetails user) {
        return user == null ? Set.of() : stations.assignedStationIds(user.getId());
    }

    @Transactional(readOnly = true)
    public PreparationTicketResponse.OpenQueue open(UUID stationId, Set<Type> permittedTypes, StaffUserDetails user) {
        var station = requireStation(stationId, permittedTypes);
        var open = tickets.search(stationId, PreparationTicket.OPEN_STATUSES, "", null, null, Pageable.unpaged())
                .map(PreparationTicketResponse::from);
        var queue = open.stream().sorted(Comparator.comparing(PreparationTicketResponse::urgent).reversed()).toList();
        return new PreparationTicketResponse.OpenQueue(PreparationStationResponse.from(station, open.getTotalElements()),
                routing.canManageWorkload(station, user), queue, new PagedModel<>(open).getMetadata());
    }

    /** Started tickets of the station, or none if the person is not assigned to it (US22). */
    @Transactional(readOnly = true)
    public List<PreparationTicket> startedForAssigned(UUID stationId, StaffUserDetails user) {
        var station = stations.findById(stationId);
        if (station.isEmpty() || !routing.isAssigned(station.get(), user)) return List.of();
        return tickets.search(stationId, Set.of(Status.IN_PROGRESS, Status.READY), "", null, null, Pageable.unpaged())
                .getContent();
    }

    @Transactional(readOnly = true)
    public Page<PreparationTicketResponse> search(UUID stationId, Set<Type> permittedTypes, Set<Status> statuses,
                                                   String tableName, Instant from, Instant until, Pageable page) {
        requireStation(stationId, permittedTypes);
        if (from != null && until != null && !from.isBefore(until)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Bitte den Zeitraum prüfen.");
        }
        return tickets.search(stationId, statuses, tableName.strip(), from, until, page)
                .map(PreparationTicketResponse::from);
    }

    @Transactional(readOnly = true)
    public Page<PreparationTicketResponse> ready(String tableName, Pageable page) {
        return tickets.search(null, Set.of(Status.READY), tableName.strip(), null, null, page)
                .map(PreparationTicketResponse::from);
    }

    @Transactional
    public void changeStatus(UUID id, Set<Type> permittedTypes, Status status) {
        var ticket = requireTicket(id, permittedTypes);
        if (ticket.advanceTo(status) && status == Status.READY) {
            events.publishEvent(new TicketReady(id, ticket.getOrderId(), ticket.getTableName(),
                    ticket.getStation().getName()));
        }
    }

    public record TicketReady(UUID ticketId, UUID orderId, String tableName, String stationName) {}

    public enum OrderStatus { IN_PROGRESS, DELIVERED, CANCELLED }

    @Transactional(readOnly = true)
    public OrderStatus orderStatus(UUID orderId) {
        var statuses = tickets.findStatusesByOrderId(orderId);
        if (statuses.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Die Bestellung wurde nicht gefunden.");
        }
        if (statuses.stream().anyMatch(PreparationTicket.OPEN_STATUSES::contains)) return OrderStatus.IN_PROGRESS;
        return statuses.contains(Status.DELIVERED) ? OrderStatus.DELIVERED : OrderStatus.CANCELLED;
    }

    @Transactional
    public void changePriority(UUID id, Set<Type> permittedTypes, boolean urgent, String reason, String actor) {
        requireTicket(id, permittedTypes).changePriority(urgent, reason, actor);
    }

    @Transactional
    public void cancel(UUID id, Set<Type> permittedTypes, String reason) {
        requireTicket(id, permittedTypes).cancel(reason);
    }

    @Transactional
    public void reassign(UUID ticketId, UUID stationId, String manager) {
        var ticket = requireTicket(ticketId, EnumSet.allOf(Type.class));
        var previousStationId = ticket.getStation().getId();
        if (previousStationId.equals(stationId)) return;
        if (!PreparationTicket.OPEN_STATUSES.contains(ticket.getStatus())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Der Auftrag ist bereits abgeschlossen.");
        }

        var destination = stations.findAllByIdForUpdate(List.of(previousStationId, stationId)).stream()
                .filter(station -> station.getId().equals(stationId)).findFirst().orElseThrow(() ->
                        new ResponseStatusException(HttpStatus.NOT_FOUND, "Die Zielstation wurde nicht gefunden."));
        if (!destination.isActive()) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Die Zielstation ist inaktiv.");
        }
        if (destination.getType() != ticket.getStation().getType()) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Die Stationen müssen dieselbe Art haben.");
        }
        ticket.reassignTo(destination);
        reassignments.save(new TicketReassignment(ticketId, previousStationId, stationId, manager));
    }

    private PreparationStation requireStation(UUID id, Set<Type> permittedTypes) {
        var station = stations.findById(id).orElseThrow(() ->
                new ResponseStatusException(HttpStatus.NOT_FOUND, "Die Station wurde nicht gefunden."));
        requireAccess(station, permittedTypes);
        return station;
    }

    private PreparationTicket requireTicket(UUID id, Set<Type> permittedTypes) {
        var ticket = tickets.findByIdForUpdate(id).orElseThrow(() ->
                new ResponseStatusException(HttpStatus.NOT_FOUND, "Der Auftrag wurde nicht gefunden."));
        requireAccess(ticket.getStation(), permittedTypes);
        return ticket;
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public PreparationTicket lockAssigned(UUID ticketId, StaffUserDetails user) {
        var ticket = requireTicket(ticketId, EnumSet.allOf(Type.class));
        requireAssigned(ticket, user);
        return ticket;
    }

    public void requireAssigned(PreparationTicket ticket, StaffUserDetails user) {
        if (!routing.isAssigned(ticket.getStation(), user)) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Du bist dieser Station nicht zugeordnet.");
        }
    }

    private static void requireAccess(PreparationStation station, Set<Type> permittedTypes) {
        if (!permittedTypes.contains(station.getType())) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Keine Berechtigung für diese Station.");
        }
    }
}
