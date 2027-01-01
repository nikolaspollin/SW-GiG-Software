package de.oth.swgigbackend.dining.application;

/** Thrown when the guest count is changed based on an outdated version of the session. */
public class SessionVersionConflictException extends RuntimeException {
    public SessionVersionConflictException() {
        super("Die Sitzung wurde gerade von jemand anderem geändert. Bitte neu laden.");
    }
}
