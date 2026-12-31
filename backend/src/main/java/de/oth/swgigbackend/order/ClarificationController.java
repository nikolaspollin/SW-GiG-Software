package de.oth.swgigbackend.order;

import de.oth.swgigbackend.order.ClarificationDtos.ClarificationView;
import de.oth.swgigbackend.order.ClarificationDtos.SuggestionView;
import de.oth.swgigbackend.order.OrderClarification.Status;
import de.oth.swgigbackend.security.StaffUserDetails;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.web.PageableDefault;
import org.springframework.data.web.PagedModel;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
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

import java.time.Instant;
import java.util.EnumSet;
import java.util.Set;
import java.util.UUID;

/** Lets service staff prepare and send questions about unclear notes of an order (US23). */
@RestController
@RequestMapping("/service")
@PreAuthorize("hasAnyRole('SERVICE', 'MANAGER')")
public class ClarificationController {
    private final ClarificationService service;

    public ClarificationController(ClarificationService service) {
        this.service = service;
    }

    @ModelAttribute
    void disableCaching(HttpServletResponse response) {
        response.setHeader(HttpHeaders.CACHE_CONTROL, "no-store");
    }

    // from (inclusive) and until (exclusive) refer to the creation of the clarification.
    @GetMapping("/clarifications")
    public PagedModel<ClarificationView> search(
            @RequestParam(defaultValue = "") String tableName,
            @RequestParam(required = false) Set<Status> status,
            @RequestParam(required = false) Instant from,
            @RequestParam(required = false) Instant until,
            @PageableDefault(size = 20, sort = "createdAt", direction = Sort.Direction.DESC) Pageable pageable) {
        var statuses = status == null || status.isEmpty() ? EnumSet.allOf(Status.class) : status;
        return new PagedModel<>(service.search(tableName, statuses, from, until, pageable));
    }

    // Only returns a text. Nothing is stored until staff save it as a draft.
    @PostMapping("/orders/{orderId}/clarifications/suggestion")
    public SuggestionView suggest(@PathVariable UUID orderId,
                                  @Valid @RequestBody ClarificationDtos.SuggestionInput input) {
        return new SuggestionView(service.suggest(orderId, input.itemId()));
    }

    @PostMapping("/clarifications/{id}/suggestion")
    public SuggestionView suggestForDraft(@PathVariable UUID id) {
        return new SuggestionView(service.suggestForDraft(id));
    }

    @PostMapping("/orders/{orderId}/clarifications")
    @ResponseStatus(HttpStatus.CREATED)
    public ClarificationView create(@PathVariable UUID orderId,
                                    @Valid @RequestBody ClarificationDtos.CreateInput input,
                                    @AuthenticationPrincipal StaffUserDetails user) {
        return service.create(orderId, user.getName(), input);
    }

    @PutMapping("/clarifications/{id}")
    public ClarificationView edit(@PathVariable UUID id, @Valid @RequestBody ClarificationDtos.EditInput input) {
        return service.edit(id, input);
    }

    @PostMapping("/clarifications/{id}/send")
    public ClarificationView send(@PathVariable UUID id, @Valid @RequestBody ClarificationDtos.SendInput input,
                                  @AuthenticationPrincipal StaffUserDetails user) {
        return service.send(id, user.getName(), input.version());
    }

    @PostMapping("/clarifications/{id}/confirmation")
    public ClarificationView confirm(@PathVariable UUID id,
                                     @Valid @RequestBody ClarificationDtos.ConfirmInput input,
                                     @AuthenticationPrincipal StaffUserDetails user) {
        return service.confirm(id, user.getName(), input.version());
    }

    @DeleteMapping("/clarifications/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(@PathVariable UUID id, @RequestParam long version) {
        service.delete(id, version);
    }
}
