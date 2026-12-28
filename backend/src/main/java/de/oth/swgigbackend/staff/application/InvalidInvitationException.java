package de.oth.swgigbackend.staff.application;

/** Thrown when an invitation link is unknown, used, replaced or expired. */
public class InvalidInvitationException extends RuntimeException {
    public InvalidInvitationException() {
        super("Der Einladungslink ist ungültig oder abgelaufen. Bitte die Leitung um eine neue Einladung.");
    }
}
