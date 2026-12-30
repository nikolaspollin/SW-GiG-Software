package de.oth.swgigbackend.floor.application;

/** Thrown when no table with the given id exists in the given room. */
public class TableNotFoundException extends RuntimeException {
    public TableNotFoundException() {
        super("Der Tisch wurde nicht gefunden.");
    }
}
