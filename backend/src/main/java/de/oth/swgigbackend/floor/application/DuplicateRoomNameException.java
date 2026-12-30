package de.oth.swgigbackend.floor.application;

/** Thrown when another room already uses the name. */
public class DuplicateRoomNameException extends RuntimeException {
    public DuplicateRoomNameException() {
        super("Es gibt schon einen Raum mit diesem Namen.");
    }
}
