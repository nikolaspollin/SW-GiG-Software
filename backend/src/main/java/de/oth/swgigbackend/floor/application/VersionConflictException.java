package de.oth.swgigbackend.floor.application;

/** Thrown when an edit is based on an outdated version of a room or table. */
public class VersionConflictException extends RuntimeException {
    public VersionConflictException() {
        super("Der Eintrag wurde gerade von jemand anderem geändert. Bitte neu laden.");
    }
}
