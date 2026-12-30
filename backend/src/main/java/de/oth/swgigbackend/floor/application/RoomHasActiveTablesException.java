package de.oth.swgigbackend.floor.application;

/** Thrown when a room with active tables should be retired. */
public class RoomHasActiveTablesException extends RuntimeException {
    public RoomHasActiveTablesException() {
        super("Der Raum hat noch aktive Tische. Lege zuerst alle Tische des Raums still.");
    }
}
