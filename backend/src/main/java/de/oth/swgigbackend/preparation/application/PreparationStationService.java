package de.oth.swgigbackend.preparation.application;

import de.oth.swgigbackend.category.persistence.CategoryRepository;
import de.oth.swgigbackend.menu.domain.LifecycleStatus;
import de.oth.swgigbackend.preparation.api.PreparationStationRequest;
import de.oth.swgigbackend.preparation.api.PreparationStationResponse;
import de.oth.swgigbackend.preparation.api.RoutingRuleRequest;
import de.oth.swgigbackend.preparation.api.RoutingRuleResponse;
import de.oth.swgigbackend.preparation.domain.PreparationStation;
import de.oth.swgigbackend.preparation.domain.PreparationStation.Type;
import de.oth.swgigbackend.preparation.domain.PreparationTicket;
import de.oth.swgigbackend.preparation.domain.RoutingRule;
import de.oth.swgigbackend.preparation.domain.RoutingRule.TargetType;
import de.oth.swgigbackend.preparation.persistence.PreparationStationRepository;
import de.oth.swgigbackend.preparation.persistence.PreparationTicketRepository;
import de.oth.swgigbackend.preparation.persistence.PreparationTicketRepository.StationWorkload;
import de.oth.swgigbackend.preparation.persistence.RoutingRuleRepository;
import de.oth.swgigbackend.product.persistence.ProductRepository;
import de.oth.swgigbackend.security.StaffUserDetails;
import de.oth.swgigbackend.staff.domain.Role;
import de.oth.swgigbackend.staff.domain.Staff;
import de.oth.swgigbackend.staff.persistence.StaffRepository;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.util.Arrays;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/** Manages stations and resolves catalog rules before checkout. */
@Service
@Transactional(readOnly = true)
public class PreparationStationService {
    private final PreparationStationRepository stations;
    private final RoutingRuleRepository rules;
    private final CategoryRepository categories;
    private final ProductRepository products;
    private final PreparationTicketRepository tickets;
    private final StaffRepository staff;

    public PreparationStationService(PreparationStationRepository stations, RoutingRuleRepository rules,
                                     CategoryRepository categories, ProductRepository products,
                                     PreparationTicketRepository tickets, StaffRepository staff) {
        this.stations = stations;
        this.rules = rules;
        this.categories = categories;
        this.products = products;
        this.tickets = tickets;
        this.staff = staff;
    }

    public Page<PreparationStationResponse> search(String name, Type type, Boolean active, UUID targetId,
                                                   Pageable pageable) {
        String pattern = "%" + name.strip().replace("!", "!!").replace("%", "!%").replace("_", "!_") + "%";
        var page = stations.search(pattern, type, active, targetId, pageable);
        if (page.isEmpty()) return page.map(station -> PreparationStationResponse.from(station, 0));

        var stationIds = page.getContent().stream().map(PreparationStation::getId).toList();
        var workload = tickets.countOpenTicketsByStation(stationIds, PreparationTicket.OPEN_STATUSES).stream()
                .collect(Collectors.toMap(StationWorkload::getStationId, StationWorkload::getOpenTickets));
        return page.map(station -> PreparationStationResponse.from(station, workload.getOrDefault(station.getId(), 0L)));
    }

    public PreparationStationResponse.Details getStation(UUID id, boolean manager) {
        var station = requireStation(id);
        var routingRules = rules.findAllByStationIdOrderByTargetTypeAscTargetIdAsc(id).stream()
                .map(RoutingRuleResponse::from).toList();
        List<UUID> staffIds = manager ? station.getStaff().stream().map(Staff::getId).toList() : List.of();
        return new PreparationStationResponse.Details(PreparationStationResponse.from(station, openTickets(id)),
                routingRules, staffIds);
    }

    public List<PreparationStationResponse.StaffOption> staffOptions() {
        return staff.findAll(Sort.by("name")).stream()
                .flatMap(member -> Arrays.stream(Type.values())
                        .filter(type -> canWorkAt(member, type))
                        .map(type -> new PreparationStationResponse.StaffOption(
                                member.getId(), member.getName(), member.getEmail(), type)))
                .toList();
    }

    public List<RoutingRuleResponse.ProductOption> productOptions() {
        return rules.findProductOptions();
    }

    @Transactional
    public PreparationStationResponse createStation(PreparationStationRequest request) {
        var station = new PreparationStation(request.name(), request.type(), request.active(),
                request.acceptingOrders(), request.capacity());
        assignStaff(station, request.staffIds());
        return PreparationStationResponse.from(stations.save(station), 0);
    }

    @Transactional
    public PreparationStationResponse updateStation(UUID id, PreparationStationRequest request) {
        var station = requireStationForUpdate(id);
        long workload = openTickets(id);
        if (!request.active()) requireNoOpenTickets(workload);
        if (workload > 0 && request.type() != station.getType()) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "Bei offenen Aufträgen kann die Stationsart nicht geändert werden.");
        }
        if (request.type() != station.getType() && request.staffIds() == null && !station.getStaff().isEmpty()) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Bitte wähle das Personal für die neue Stationsart.");
        }
        station.update(request.name(), request.type(), request.active(), request.acceptingOrders(), request.capacity());
        assignStaff(station, request.staffIds());
        return PreparationStationResponse.from(station, workload);
    }

    private void assignStaff(PreparationStation station, Set<UUID> ids) {
        if (ids == null) return;
        var members = staff.findAllById(ids);
        if (members.size() != ids.size() || members.stream().anyMatch(m -> !canWorkAt(m, station.getType()))) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "Bitte wähle nur aktive Personen mit passender Rolle.");
        }
        station.assignStaff(members);
    }

    private static boolean canWorkAt(Staff member, Type type) {
        var requiredRole = Role.Name.valueOf(type.name());
        return member.isActive() && member.getRoles().stream().anyMatch(role -> role.getName() == requiredRole);
    }

    boolean canManageWorkload(PreparationStation station, StaffUserDetails user) {
        if (!station.isActive() || user == null) return false;
        return user.getRoles().contains("MANAGER") || isAssigned(station, user);
    }

    PreparationStation requireForPlanning(UUID id, StaffUserDetails user) {
        var station = requireStation(id);
        if (!canManageWorkload(station, user)) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Keine Berechtigung für diese Station.");
        }
        return station;
    }

    /** Checks the current assignment, so removing someone takes effect while they are still signed in. */
    boolean isAssigned(PreparationStation station, StaffUserDetails user) {
        var role = station.getType().name();
        return user.getRoles().contains(role)
                && stations.hasAssignedStaff(station.getId(), user.getId(), Role.Name.valueOf(role));
    }

    @Transactional
    public void changeAvailability(UUID id, PreparationStationRequest.Availability request, StaffUserDetails user) {
        var station = requireStationForUpdate(id);
        if (!canManageWorkload(station, user)) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN,
                    "Du darfst die Annahme und Kapazität dieser Station nicht ändern.");
        }
        station.changeAvailability(request.acceptingOrders(), request.capacity());
    }

    @Transactional
    public void deactivateStation(UUID id) {
        var station = requireStationForUpdate(id);
        requireNoOpenTickets(openTickets(id));
        station.deactivate();
    }

    @Transactional
    public RoutingRuleResponse createRule(RoutingRuleRequest request) {
        var station = requireStation(request.stationId());
        validateTarget(request);
        var rule = new RoutingRule(station, request.targetType(), request.targetId(), request.active());
        return RoutingRuleResponse.from(rules.save(rule));
    }

    @Transactional
    public RoutingRuleResponse updateRule(UUID id, RoutingRuleRequest request) {
        var rule = requireRule(id);
        var station = requireStation(request.stationId());
        if (request.active() || request.targetType() != rule.getTargetType()
                || !request.targetId().equals(rule.getTargetId())) {
            validateTarget(request);
        }
        rule.update(station, request.targetType(), request.targetId(), request.active());
        return RoutingRuleResponse.from(rule);
    }

    @Transactional
    public void deleteRule(UUID id) {
        rules.delete(requireRule(id));
    }

    public UUID resolveForOrder(UUID productId) {
        var station = requireStation(findStationForItem(productId));
        requireAcceptingOrders(station);
        return station.getId();
    }

    UUID findStationForItem(UUID productId) {
        return rules.findMatchingStationIds(productId).stream().findFirst()
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.CONFLICT,
                        "Für diesen Artikel ist keine Station zugeordnet."));
    }

    static void requireAcceptingOrders(PreparationStation station) {
        if (!station.isAcceptingOrders()) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "Die Station „" + station.getName() + "“ nimmt gerade keine Bestellungen an.");
        }
    }

    private long openTickets(UUID id) {
        return tickets.countByStationIdAndStatusIn(id, PreparationTicket.OPEN_STATUSES);
    }

    private static void requireNoOpenTickets(long workload) {
        if (workload > 0) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "Die Station kann erst ohne offene Aufträge deaktiviert werden.");
        }
    }

    private PreparationStation requireStationForUpdate(UUID id) {
        return stations.findAllByIdForUpdate(List.of(id)).stream().findFirst().orElseThrow(() ->
                new ResponseStatusException(HttpStatus.NOT_FOUND, "Die Station wurde nicht gefunden."));
    }

    private PreparationStation requireStation(UUID id) {
        return stations.findById(id).orElseThrow(() ->
                new ResponseStatusException(HttpStatus.NOT_FOUND, "Die Station wurde nicht gefunden."));
    }

    private RoutingRule requireRule(UUID id) {
        return rules.findById(id).orElseThrow(() ->
                new ResponseStatusException(HttpStatus.NOT_FOUND, "Die Zuordnung wurde nicht gefunden."));
    }

    private void validateTarget(RoutingRuleRequest request) {
        if (request.targetType() == TargetType.PRODUCT) {
            var product = products.findById(request.targetId()).orElseThrow(() ->
                    new ResponseStatusException(HttpStatus.NOT_FOUND, "Das Produkt wurde nicht gefunden."));
            if (product.getLifecycleStatus() == LifecycleStatus.ARCHIVED
                    || product.getCategory().getLifecycleStatus() == LifecycleStatus.ARCHIVED) {
                throw new ResponseStatusException(HttpStatus.CONFLICT,
                        "Das Produkt oder seine Kategorie wurde archiviert.");
            }
            return;
        }
        var category = categories.findByIdForUpdate(request.targetId())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND,
                        "Die Kategorie wurde nicht gefunden."));
        if (category.getLifecycleStatus() == LifecycleStatus.ARCHIVED) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "Archivierte Kategorien können keiner Station zugeordnet werden.");
        }
    }
}
