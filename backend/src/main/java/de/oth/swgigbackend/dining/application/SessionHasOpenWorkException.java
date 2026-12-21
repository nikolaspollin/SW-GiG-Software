package de.oth.swgigbackend.dining.application;

/** Thrown when a session should be closed while orders are still being prepared or the bill is open. */
public class SessionHasOpenWorkException extends RuntimeException {
    public SessionHasOpenWorkException() {
        super("Die Sitzung hat noch offene Bestellungen oder eine offene Rechnung.");
    }
}
