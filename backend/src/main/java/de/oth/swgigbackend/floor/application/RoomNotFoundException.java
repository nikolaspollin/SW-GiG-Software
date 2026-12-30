package de.oth.swgigbackend.floor.application;

/** Thrown when no room exists for the given id. */
public class RoomNotFoundException extends RuntimeException {
    public RoomNotFoundException() {
        super("Der Raum wurde nicht gefunden.");
    }
}
