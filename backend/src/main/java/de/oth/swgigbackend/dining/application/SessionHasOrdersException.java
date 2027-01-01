package de.oth.swgigbackend.dining.application;

/** Thrown when a session with submitted orders should be cancelled instead of closed. */
public class SessionHasOrdersException extends RuntimeException {
    public SessionHasOrdersException() {
        super("Die Sitzung hat schon Bestellungen und kann nur geschlossen werden.");
    }
}
