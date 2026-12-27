package de.oth.swgigbackend.preparation.api;

import de.oth.swgigbackend.preparation.application.BatchAdvisor;
import de.oth.swgigbackend.preparation.application.PreparationBatchService;
import de.oth.swgigbackend.preparation.application.PreparationBatchService.View;
import de.oth.swgigbackend.preparation.domain.PreparationBatch.Item;
import de.oth.swgigbackend.preparation.domain.PreparationBatch.Status;
import de.oth.swgigbackend.security.StaffUserDetails;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import org.springframework.dao.ConcurrencyFailureException;
import org.springframework.data.domain.PageRequest;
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
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;
import java.util.Set;
import java.util.UUID;

@RestController
@RequestMapping("/preparation-stations/{stationId}/batches")
@PreAuthorize("hasAnyRole('KITCHEN', 'BAR', 'MANAGER')")
public class PreparationBatchController {
    public record Selection(@NotNull Long version, @NotNull @Size(min = 2) Set<@NotNull UUID> itemIds) {}

    private final PreparationBatchService service;
    private final BatchAdvisor advisor;

    public PreparationBatchController(PreparationBatchService service, BatchAdvisor advisor) {
        this.service = service;
        this.advisor = advisor;
    }

    @GetMapping
    public PagedModel<View> search(@PathVariable UUID stationId, @AuthenticationPrincipal StaffUserDetails user,
                                   @RequestParam(required = false) Status status,
                                   @RequestParam(defaultValue = "") @Size(max = 255) String product,
                                   @RequestParam(defaultValue = "0") @Min(0) int page) {
        return new PagedModel<>(service.search(stationId, user, status, product, PageRequest.of(page, 10)));
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public View create(@PathVariable UUID stationId, @AuthenticationPrincipal StaffUserDetails user) {
        var selection = advisor.suggest(service.options(stationId, user));
        return service.create(stationId, user, selection);
    }

    @GetMapping("/{id}/choices")
    public List<Item> choices(@PathVariable UUID stationId, @AuthenticationPrincipal StaffUserDetails user,
                              @PathVariable UUID id, @RequestParam long version) {
        return service.choices(stationId, user, id, version);
    }

    @PutMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void edit(@PathVariable UUID stationId, @AuthenticationPrincipal StaffUserDetails user,
                     @PathVariable UUID id, @Valid @RequestBody Selection selection) {
        service.edit(stationId, user, id, selection.version(), selection.itemIds());
    }

    @PostMapping("/{id}/approve")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void approve(@PathVariable UUID stationId, @AuthenticationPrincipal StaffUserDetails user,
                        @PathVariable UUID id, @RequestParam long version) {
        service.approve(stationId, user, id, version);
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void discard(@PathVariable UUID stationId, @AuthenticationPrincipal StaffUserDetails user,
                        @PathVariable UUID id, @RequestParam long version) {
        service.discard(stationId, user, id, version);
    }

    @DeleteMapping("/{id}/items/{itemId}")
    @PreAuthorize("hasRole('MANAGER')")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void remove(@PathVariable UUID stationId, @AuthenticationPrincipal StaffUserDetails user,
                       @PathVariable UUID id, @PathVariable UUID itemId, @RequestParam long version) {
        service.remove(stationId, user, id, version, itemId);
    }

    @ExceptionHandler(ResponseStatusException.class)
    ProblemDetail handleStatus(ResponseStatusException exception) {
        return exception.getBody();
    }

    @ExceptionHandler(ConcurrencyFailureException.class)
    ProblemDetail handleConflict() {
        return ProblemDetail.forStatusAndDetail(HttpStatus.CONFLICT, "Die Gruppe wurde geändert. Bitte aktualisieren.");
    }
}
