package de.oth.swgigbackend.dining.application;

/** Thrown when a table already has an open session, e.g. because two staff opened it at the same time. */
public class TableOccupiedException extends RuntimeException {
    public TableOccupiedException() {
        super("Am Tisch läuft schon eine Sitzung.");
    }
}
