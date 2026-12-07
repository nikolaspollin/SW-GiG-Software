package de.oth.swgigbackend.preparation.application;

import de.oth.swgigbackend.category.persistence.CategoryRepository;
import de.oth.swgigbackend.menu.domain.LifecycleStatus;
import de.oth.swgigbackend.preparation.api.PreparationStationRequest;
import de.oth.swgigbackend.preparation.api.PreparationStationResponse;
import de.oth.swgigbackend.preparation.api.RoutingRuleRequest;
import de.oth.swgigbackend.preparation.api.RoutingRuleResponse;
import de.oth.swgigbackend.preparation.domain.PreparationStation;
import de.oth.swgigbackend.preparation.domain.PreparationStation.Type;
import de.oth.swgigbackend.preparation.domain.RoutingRule;
import de.oth.swgigbackend.preparation.domain.RoutingRule.TargetType;
import de.oth.swgigbackend.preparation.persistence.PreparationStationRepository;
import de.oth.swgigbackend.preparation.persistence.RoutingRuleRepository;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;
import java.util.UUID;

@Service
@Transactional(readOnly = true)
public class PreparationStationService {
    private final PreparationStationRepository stations;
    private final RoutingRuleRepository rules;
    private final CategoryRepository categories;

    public PreparationStationService(PreparationStationRepository stations, RoutingRuleRepository rules,
                                     CategoryRepository categories) {
        this.stations = stations;
        this.rules = rules;
        this.categories = categories;
    }

    public Page<PreparationStationResponse> search(String name, Type type, Boolean active, UUID targetId,
                                                   Pageable pageable) {
        String pattern = "%" + name.strip().replace("!", "!!").replace("%", "!%").replace("_", "!_") + "%";
        return stations.search(pattern, type, active, targetId, pageable).map(PreparationStationResponse::from);
    }

    public PreparationStationResponse.Details getStation(UUID id) {
        var station = PreparationStationResponse.from(requireStation(id));
        var routingRules = rules.findAllByStationIdOrderByTargetTypeAscTargetIdAsc(id).stream()
                .map(RoutingRuleResponse::from).toList();
        return new PreparationStationResponse.Details(station, routingRules);
    }

    @Transactional
    public PreparationStationResponse createStation(PreparationStationRequest request) {
        var station = new PreparationStation(request.name(), request.type(), request.active(),
                request.acceptingOrders(), request.capacity());
        return PreparationStationResponse.from(stations.save(station));
    }

    @Transactional
    public PreparationStationResponse updateStation(UUID id, PreparationStationRequest request) {
        var station = requireStation(id);
        station.update(request.name(), request.type(), request.active(), request.acceptingOrders(), request.capacity());
        return PreparationStationResponse.from(station);
    }

    @Transactional
    public void deactivateStation(UUID id) {
        requireStation(id).deactivate();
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

    /** Order submission uses the product and category IDs from the catalog. */
    public UUID resolveForOrder(UUID productId, UUID categoryId) {
        var rule = rules.findMatchingRules(productId, categoryId).stream().findFirst()
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.CONFLICT,
                        "Für diesen Artikel ist keine Station zugeordnet."));
        var station = rule.getStation();
        if (!station.isAcceptingOrders()) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "Die Station „" + station.getName() + "“ nimmt gerade keine Bestellungen an.");
        }
        return station.getId();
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
        if (request.targetType() != TargetType.CATEGORY) return;

        var category = categories.findAllByIdForUpdate(List.of(request.targetId())).stream().findFirst()
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND,
                        "Die Kategorie wurde nicht gefunden."));
        if (category.getLifecycleStatus() == LifecycleStatus.ARCHIVED) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "Archivierte Kategorien können keiner Station zugeordnet werden.");
        }
    }
}
