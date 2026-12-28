package de.oth.swgigbackend.staff.application;

import de.oth.swgigbackend.staff.api.StaffCreateRequest;
import de.oth.swgigbackend.staff.api.StaffResponse;
import org.springframework.stereotype.Service;

import java.util.UUID;

/** Creates staff accounts and sends their invitations by email. */
@Service
public class StaffOnboardingService {
    private final StaffService staffService;
    private final StaffInvitationService invitationService;
    private final AccountNotificationService notificationService;

    public StaffOnboardingService(StaffService staffService, StaffInvitationService invitationService,
                                  AccountNotificationService notificationService) {
        this.staffService = staffService;
        this.invitationService = invitationService;
        this.notificationService = notificationService;
    }

    // Deliberately not transactional: the account is saved first, then the email is sent. A slow or failing
    // email provider neither blocks the database nor undoes the account.
    public StaffResponse createAndInvite(StaffCreateRequest request) {
        return deliver(staffService.createStaff(request));
    }

    public StaffResponse inviteAgain(UUID staffId) {
        return deliver(invitationService.renew(staffId));
    }

    private StaffResponse deliver(IssuedInvitation invitation) {
        // Someone created as inactive is invited later, once a manager activates the account.
        // If the email fails, the manager sees the status "not sent" and can try again.
        if (invitation.active() && notificationService.sendInvitation(invitation))
            invitationService.markSent(invitation);
        return staffService.getStaff(invitation.staffId());
    }
}
