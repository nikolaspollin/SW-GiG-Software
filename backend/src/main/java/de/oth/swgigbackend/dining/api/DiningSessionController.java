package de.oth.swgigbackend.dining.api;

import de.oth.swgigbackend.dining.application.DiningSessionService;
import de.oth.swgigbackend.dining.application.TableAccessTokenService;
import de.oth.swgigbackend.dining.domain.DiningSession.Status;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.data.web.PagedModel;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.support.ServletUriComponentsBuilder;

import java.time.LocalDate;
import java.util.UUID;

/** REST API for dining sessions: service staff seat guests, change the guest count and end the visit. */
@RestController
@RequestMapping("/dining-sessions")
@PreAuthorize("hasAnyRole('SERVICE', 'MANAGER')")
public class DiningSessionController {
    private final DiningSessionService sessionService;
    private final TableAccessTokenService tokenService;

    public DiningSessionController(DiningSessionService sessionService, TableAccessTokenService tokenService) {
        this.sessionService = sessionService;
        this.tokenService = tokenService;
    }

    @GetMapping
    public PagedModel<SessionResponse> search(
            @RequestParam(required = false) UUID roomId,
            @RequestParam(required = false) UUID tableId,
            @RequestParam(required = false) Status status,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date,
            @RequestParam(defaultValue = "0") @Min(0) int page,
            @RequestParam(defaultValue = "20") @Min(1) @Max(50) int size) {
        // Newest visits first; the id keeps the order stable for sessions opened in the same instant.
        var sort = Sort.by(Sort.Order.desc("openedAt"), Sort.Order.asc("id"));
        return new PagedModel<>(sessionService.search(roomId, tableId, status, date, PageRequest.of(page, size, sort)));
    }

    @GetMapping("/{id}")
    public SessionResponse getSession(@PathVariable UUID id) {
        return sessionService.getSession(id);
    }

    @PostMapping
    public ResponseEntity<SessionResponse> open(@Valid @RequestBody SessionOpenRequest request) {
        var session = sessionService.open(request);
        var location = ServletUriComponentsBuilder.fromCurrentRequest().path("/{id}")
                .buildAndExpand(session.id()).toUri();
        return ResponseEntity.created(location).body(session);
    }

    @PutMapping("/{id}")
    public SessionResponse changeGuestCount(@PathVariable UUID id, @Valid @RequestBody SessionUpdateRequest request) {
        return sessionService.changeGuestCount(id, request.guestCount());
    }

    @PutMapping("/{id}/status")
    public SessionResponse end(@PathVariable UUID id, @Valid @RequestBody SessionStatusRequest request) {
        return sessionService.end(id, request.status());
    }

    // The service staff shows this code to the guests of the visit, e.g. on a screen or a slip of paper.
    @GetMapping("/{id}/access-token")
    public AccessTokenResponse currentAccessToken(@PathVariable UUID id) {
        return tokenService.currentForSession(id);
    }

    @PostMapping("/{id}/access-tokens")
    public ResponseEntity<AccessTokenResponse> issueAccessToken(@PathVariable UUID id) {
        return TableAccessTokenController.created(tokenService.issueNew(id));
    }
}
