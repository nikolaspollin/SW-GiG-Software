package de.oth.swgigbackend.staff.application;

import de.oth.swgigbackend.email.EmailClient;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClientResponseException;

/** Writes the emails about staff accounts and hands them to the email client. */
@Service
public class AccountNotificationService {
    private static final Logger log = LoggerFactory.getLogger(AccountNotificationService.class);

    private final EmailClient emailClient;
    private final String invitationUrl;

    public AccountNotificationService(EmailClient emailClient,
                                      @Value("${gig.invitation-url:http://localhost:4200/invitation}") String invitationUrl) {
        this.emailClient = emailClient;
        this.invitationUrl = invitationUrl;
    }

    /** Sends the link with which a new staff member chooses their password. Returns false if no email went out. */
    public boolean sendInvitation(IssuedInvitation invitation) {
        // Browsers never send the part after "#" to a server, so the token stays out of access logs.
        var link = invitationUrl + "#token=" + invitation.token();
        var text = """
                Hallo %s,

                für dich wurde ein Personalkonto bei GIG angelegt. Lege hier dein Passwort fest:
                %s

                Der Link gilt %d Stunden und nur einmal.
                """.formatted(invitation.name(), link, StaffInvitationService.VALID_FOR.toHours());
        try {
            emailClient.send(invitation.email(), "Deine Einladung zu GIG", text);
            return true;
        } catch (EmailClient.NotConfiguredException exception) {
            // Without an email account the link would be lost, so invitations can still be tried out locally.
            log.warn("Email is not configured, invitation link for staff member {}: {}", invitation.staffId(), link);
        } catch (RuntimeException exception) {
            log.warn("Invitation for staff member {} could not be sent: {}", invitation.staffId(), reason(exception));
        }
        return false;
    }

    // Never the full message: responses of the email service can repeat the recipient's address.
    private static String reason(RuntimeException exception) {
        return exception instanceof RestClientResponseException response
                ? "HTTP " + response.getStatusCode().value()
                : exception.getClass().getSimpleName();
    }
}
