package de.oth.swgigbackend.staff.application;

/** Thrown when a change would leave the restaurant without an active manager. */
public class LastManagerException extends RuntimeException {
    public LastManagerException() {
        super("Es muss mindestens eine aktive Person mit der Rolle Leitung bleiben.");
    }
}
