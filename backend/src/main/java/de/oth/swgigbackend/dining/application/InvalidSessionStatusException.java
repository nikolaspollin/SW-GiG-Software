package de.oth.swgigbackend.dining.application;

/** Thrown when a session should be set back to open; a new visit always gets a new session. */
public class InvalidSessionStatusException extends RuntimeException {
    public InvalidSessionStatusException() {
        super("Eine Sitzung kann nur geschlossen oder storniert werden.");
    }
}
