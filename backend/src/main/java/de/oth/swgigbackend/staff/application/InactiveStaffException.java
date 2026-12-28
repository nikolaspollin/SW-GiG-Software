package de.oth.swgigbackend.staff.application;

/** Thrown when a deactivated person should be invited. */
public class InactiveStaffException extends RuntimeException {
    public InactiveStaffException() {
        super("Das Konto ist deaktiviert. Aktiviere es, bevor du die Einladung sendest.");
    }
}
