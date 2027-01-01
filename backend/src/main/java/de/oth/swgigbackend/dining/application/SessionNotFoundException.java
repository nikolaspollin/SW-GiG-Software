package de.oth.swgigbackend.dining.application;

/** Thrown when no dining session exists with the requested id. */
public class SessionNotFoundException extends RuntimeException {
    public SessionNotFoundException() {
        super("Die Sitzung wurde nicht gefunden.");
    }
}
