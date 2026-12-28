package de.oth.swgigbackend.staff.application;

/** Thrown when a person who already has a password should be invited again. */
public class InvitationAlreadyAcceptedException extends RuntimeException {
    public InvitationAlreadyAcceptedException() {
        super("Die Person hat ihr Passwort schon festgelegt.");
    }
}
