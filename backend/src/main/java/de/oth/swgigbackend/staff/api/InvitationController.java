package de.oth.swgigbackend.staff.api;

import de.oth.swgigbackend.staff.application.StaffInvitationService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** REST API for invited staff, who have no login yet and prove themselves with the token from their email. */
@RestController
@RequestMapping("/invitations")
@PreAuthorize("permitAll()")
public class InvitationController {
    private final StaffInvitationService invitationService;

    public InvitationController(StaffInvitationService invitationService) {
        this.invitationService = invitationService;
    }

    @PostMapping("/lookup")
    public InvitationResponse lookup(@Valid @RequestBody InvitationLookupRequest request) {
        return invitationService.find(request.token());
    }

    @PostMapping("/acceptance")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void accept(@Valid @RequestBody InvitationAcceptRequest request) {
        invitationService.accept(request.token(), request.password());
    }
}
