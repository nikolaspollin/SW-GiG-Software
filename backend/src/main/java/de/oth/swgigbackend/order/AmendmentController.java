package de.oth.swgigbackend.order;

import de.oth.swgigbackend.order.AmendmentDtos.AmendmentView;
import de.oth.swgigbackend.order.OrderAmendment.Status;
import de.oth.swgigbackend.security.StaffUserDetails;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import org.springframework.dao.ConcurrencyFailureException;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.web.PageableDefault;
import org.springframework.data.web.PagedModel;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import java.time.Instant;
import java.util.EnumSet;
import java.util.Set;
import java.util.UUID;

/**
 * Lets service staff correct submitted orders.
 * Deliberately not below /orders: those routes are open to guests without a staff login (US41).
 */
@RestController
@RequestMapping("/service")
@PreAuthorize("hasAnyRole('SERVICE', 'MANAGER')")
public class AmendmentController {
    private final AmendmentService service;

    public AmendmentController(AmendmentService service) {
        this.service = service;
    }

    @ModelAttribute
    void disableCaching(HttpServletResponse response) {
        response.setHeader(HttpHeaders.CACHE_CONTROL, "no-store");
    }

    // from (inclusive) and until (exclusive) refer to the creation of the amendment.
    @GetMapping("/amendments")
    public PagedModel<AmendmentView> search(
            @RequestParam(defaultValue = "") String tableName,
            @RequestParam(required = false) Set<Status> status,
            @RequestParam(required = false) Instant from,
            @RequestParam(required = false) Instant until,
            @PageableDefault(size = 20, sort = "createdAt", direction = Sort.Direction.DESC) Pageable pageable) {
        var statuses = status == null || status.isEmpty() ? EnumSet.allOf(Status.class) : status;
        return new PagedModel<>(service.search(tableName, statuses, from, until, pageable));
    }

    // The status tells whether the amendment was applied right away or waits for production.
    @PostMapping("/orders/{orderId}/amendments")
    @ResponseStatus(HttpStatus.CREATED)
    public AmendmentView create(@PathVariable UUID orderId, @Valid @RequestBody AmendmentDtos.CreateInput input,
                                @AuthenticationPrincipal StaffUserDetails user) {
        return service.create(orderId, user.getName(), input);
    }

    @PutMapping("/amendments/{id}")
    public AmendmentView edit(@PathVariable UUID id, @Valid @RequestBody AmendmentDtos.EditInput input,
                              @AuthenticationPrincipal StaffUserDetails user) {
        return service.edit(id, user.getName(), input);
    }

    // Cancelled amendments are kept for the history.
    @DeleteMapping("/amendments/{id}")
    public AmendmentView cancel(@PathVariable UUID id, @AuthenticationPrincipal StaffUserDetails user) {
        return service.cancel(id, user.getName());
    }

    @ExceptionHandler(ResponseStatusException.class)
    ProblemDetail handleStatus(ResponseStatusException exception) {
        return exception.getBody();
    }

    @ExceptionHandler(ConcurrencyFailureException.class)
    ProblemDetail handleConcurrentChange() {
        return ProblemDetail.forStatusAndDetail(HttpStatus.CONFLICT,
                "Die Bestellung wird gerade geändert. Bitte erneut versuchen.");
    }
}
