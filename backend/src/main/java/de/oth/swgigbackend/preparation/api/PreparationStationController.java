package de.oth.swgigbackend.preparation.api;

import de.oth.swgigbackend.preparation.application.PreparationStationService;
import de.oth.swgigbackend.preparation.domain.PreparationStation.Type;
import de.oth.swgigbackend.security.StaffUserDetails;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Size;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.data.web.PagedModel;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;
import java.util.UUID;

/** Station management and catalog assignments for the manager. */
@RestController
@PreAuthorize("hasRole('MANAGER')")
public class PreparationStationController {
    private final PreparationStationService service;

    public PreparationStationController(PreparationStationService service) {
        this.service = service;
    }

    @GetMapping("/preparation-stations")
    @PreAuthorize("isAuthenticated()")
    public PagedModel<PreparationStationResponse> search(
            @RequestParam(defaultValue = "") @Size(max = 120) String name,
            @RequestParam(required = false) Type type,
            @RequestParam(required = false) Boolean active,
            @RequestParam(required = false) UUID targetId,
            @RequestParam(defaultValue = "0") @Min(0) int page,
            @RequestParam(defaultValue = "20") @Min(1) @Max(50) int size) {
        var sort = Sort.by(Sort.Order.asc("name").ignoreCase(), Sort.Order.asc("id"));
        return new PagedModel<>(service.search(name, type, active, targetId, PageRequest.of(page, size, sort)));
    }

    @GetMapping("/preparation-stations/{id}")
    @PreAuthorize("isAuthenticated()")
    public PreparationStationResponse.Details getStation(@PathVariable UUID id, HttpServletRequest user) {
        return service.getStation(id, user.isUserInRole("MANAGER"));
    }

    @GetMapping("/preparation-stations/staff")
    public List<PreparationStationResponse.StaffOption> staffOptions() {
        return service.staffOptions();
    }

    @PutMapping("/preparation-stations/{id}/availability")
    @PreAuthorize("hasAnyRole('KITCHEN', 'BAR', 'MANAGER')")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void changeAvailability(@PathVariable UUID id,
                                   @Valid @RequestBody PreparationStationRequest.Availability request,
                                   @AuthenticationPrincipal StaffUserDetails user) {
        service.changeAvailability(id, request, user);
    }

    @PostMapping("/preparation-stations")
    @ResponseStatus(HttpStatus.CREATED)
    public PreparationStationResponse createStation(@Valid @RequestBody PreparationStationRequest request) {
        return service.createStation(request);
    }

    @PutMapping("/preparation-stations/{id}")
    public PreparationStationResponse updateStation(@PathVariable UUID id,
                                                     @Valid @RequestBody PreparationStationRequest request) {
        return service.updateStation(id, request);
    }

    @DeleteMapping("/preparation-stations/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void deactivateStation(@PathVariable UUID id) {
        service.deactivateStation(id);
    }

    @GetMapping("/station-routing-rules/products")
    @PreAuthorize("isAuthenticated()")
    public List<RoutingRuleResponse.ProductOption> productOptions() {
        return service.productOptions();
    }

    @PostMapping("/station-routing-rules")
    @ResponseStatus(HttpStatus.CREATED)
    public RoutingRuleResponse createRule(@Valid @RequestBody RoutingRuleRequest request) {
        return service.createRule(request);
    }

    @PutMapping("/station-routing-rules/{id}")
    public RoutingRuleResponse updateRule(@PathVariable UUID id, @Valid @RequestBody RoutingRuleRequest request) {
        return service.updateRule(id, request);
    }

    @DeleteMapping("/station-routing-rules/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void deleteRule(@PathVariable UUID id) {
        service.deleteRule(id);
    }

    @ExceptionHandler(ResponseStatusException.class)
    @PreAuthorize("isAuthenticated()")
    ProblemDetail handleStatus(ResponseStatusException exception) {
        return exception.getBody();
    }

    @ExceptionHandler(DataIntegrityViolationException.class)
    ProblemDetail handleDuplicateRule() {
        return ProblemDetail.forStatusAndDetail(HttpStatus.CONFLICT,
                "Für dieses Produkt oder diese Kategorie gibt es bereits eine Zuordnung.");
    }

    @ExceptionHandler(OptimisticLockingFailureException.class)
    ProblemDetail handleConcurrentEdit() {
        return ProblemDetail.forStatusAndDetail(HttpStatus.CONFLICT,
                "Die Daten wurden gleichzeitig geändert. Bitte lade die Station neu.");
    }
}
