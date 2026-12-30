package de.oth.swgigbackend.floor.application;

/** Thrown when an active table should be placed in a retired room. */
public class RetiredRoomException extends RuntimeException {
    public RetiredRoomException() {
        super("Der Raum ist stillgelegt. Aktiviere zuerst den Raum.");
    }
}
