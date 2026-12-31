package de.oth.swgigbackend.preparation.api;

import de.oth.swgigbackend.preparation.application.ShortageService;
import de.oth.swgigbackend.preparation.domain.PreparationTicket;
import de.oth.swgigbackend.preparation.domain.Shortage;
import de.oth.swgigbackend.security.StaffUserDetails;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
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
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import java.util.Map;
import java.util.Set;
import java.util.UUID;

@RestController
@RequestMapping("/preparation-tickets")
public class ShortageController {
    public record Report(@NotBlank @Size(max = 500) String reason,
                         @NotEmpty @Size(max = 100) Set<@NotNull UUID> itemIds) {}
    public record Decision(@NotNull Long version,
                           @NotNull @Size(max = 100) Map<UUID, @NotNull @Min(0) @Max(99) Integer> remaining) {}

    private final ShortageService shortages;

    public ShortageController(ShortageService shortages) {
        this.shortages = shortages;
    }

    @PostMapping("/{ticketId}/shortages")
    @PreAuthorize("hasAnyRole('KITCHEN', 'BAR')")
    @ResponseStatus(HttpStatus.CREATED)
    public Shortage.View report(@PathVariable UUID ticketId, @Valid @RequestBody Report input,
                                @AuthenticationPrincipal StaffUserDetails user) {
        return shortages.report(ticketId, user, input.reason(), input.itemIds());
    }

    @PutMapping("/{ticketId}/shortages/{id}")
    @PreAuthorize("hasAnyRole('KITCHEN', 'BAR')")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void edit(@PathVariable UUID ticketId, @PathVariable UUID id, @RequestParam long version,
                     @Valid @RequestBody Report input, @AuthenticationPrincipal StaffUserDetails user) {
        shortages.edit(ticketId, id, version, user, input.reason(), input.itemIds());
    }

    @DeleteMapping("/{ticketId}/shortages/{id}")
    @PreAuthorize("hasAnyRole('KITCHEN', 'BAR')")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void withdraw(@PathVariable UUID ticketId, @PathVariable UUID id, @RequestParam long version,
                         @AuthenticationPrincipal StaffUserDetails user) {
        shortages.withdraw(ticketId, id, version, user);
    }

    @GetMapping("/shortages")
    @PreAuthorize("hasRole('SERVICE')")
    public PagedModel<Shortage.View> search(@RequestParam(defaultValue = "") @Size(max = 120) String tableName,
                                            @RequestParam(required = false) Shortage.Status status,
                                            @RequestParam(defaultValue = "ASC") Sort.Direction sort,
                                            @RequestParam(defaultValue = "0") @Min(0) int page,
                                            @RequestParam(defaultValue = "10") @Min(1) @Max(50) int size) {
        var request = PageRequest.of(page, size, sort, "reportedAt", "id");
        return new PagedModel<>(shortages.search(tableName, status, request));
    }

    @PostMapping("/shortages/{id}/decision")
    @PreAuthorize("hasRole('SERVICE')")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void decide(@PathVariable UUID id, @Valid @RequestBody Decision input,
                       @AuthenticationPrincipal StaffUserDetails user) {
        shortages.decide(id, input.version(), input.remaining(), user.getName());
    }

    @ExceptionHandler(ResponseStatusException.class)
    ProblemDetail handleStatus(ResponseStatusException exception) {
        return exception.getBody();
    }

    @ExceptionHandler(PreparationTicket.InvalidChange.class)
    ProblemDetail handleConflict(PreparationTicket.InvalidChange exception) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.CONFLICT, exception.getMessage());
    }

    @ExceptionHandler(IllegalArgumentException.class)
    ProblemDetail handleInput(IllegalArgumentException exception) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST, exception.getMessage());
    }
}
