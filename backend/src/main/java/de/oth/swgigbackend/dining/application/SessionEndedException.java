package de.oth.swgigbackend.dining.application;

/** Thrown when a closed or cancelled session should be changed. */
public class SessionEndedException extends RuntimeException {
    public SessionEndedException() {
        super("Die Sitzung ist schon beendet.");
    }
}
