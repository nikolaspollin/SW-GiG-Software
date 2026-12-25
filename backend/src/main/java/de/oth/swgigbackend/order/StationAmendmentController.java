package de.oth.swgigbackend.order;

import de.oth.swgigbackend.order.AmendmentDtos.StationAmendmentView;
import de.oth.swgigbackend.security.StaffUserDetails;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

/** Lets the staff of a station decide on corrections of tickets it already started (US22). */
@RestController
@RequestMapping("/preparation-tickets")
@PreAuthorize("hasAnyRole('KITCHEN', 'BAR')")
public class StationAmendmentController {
    private final AmendmentService service;

    public StationAmendmentController(AmendmentService service) {
        this.service = service;
    }

    @GetMapping("/amendments")
    public List<StationAmendmentView> awaitingDecision(@RequestParam UUID stationId,
                                                       @AuthenticationPrincipal StaffUserDetails user) {
        return service.awaitingDecision(stationId, user);
    }

    @PostMapping("/{ticketId}/amendments/{id}/approval")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void approve(@PathVariable UUID ticketId, @PathVariable UUID id,
                        @Valid @RequestBody AmendmentDtos.ApprovalInput input,
                        @AuthenticationPrincipal StaffUserDetails user) {
        service.approve(ticketId, id, user, input.version());
    }

    @PostMapping("/{ticketId}/amendments/{id}/rejection")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void reject(@PathVariable UUID ticketId, @PathVariable UUID id,
                       @Valid @RequestBody AmendmentDtos.RejectionInput input,
                       @AuthenticationPrincipal StaffUserDetails user) {
        service.reject(ticketId, id, user, input);
    }
}
