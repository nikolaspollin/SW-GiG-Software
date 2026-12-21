package de.oth.swgigbackend.dining.application;

/** Thrown when a session should be opened at a retired table or in a retired room. */
public class TableNotAvailableException extends RuntimeException {
    public TableNotAvailableException() {
        super("Der Tisch ist stillgelegt. Dort können keine Gäste platziert werden.");
    }
}
