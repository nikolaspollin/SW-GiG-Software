package de.oth.swgigbackend.floor.application;

/** Thrown when a table with an open dining session should be retired. */
public class TableInUseException extends RuntimeException {
    public TableInUseException() {
        super("Der Tisch hat eine offene Sitzung und kann nicht stillgelegt werden.");
    }
}
