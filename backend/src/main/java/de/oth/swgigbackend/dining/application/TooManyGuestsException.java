package de.oth.swgigbackend.dining.application;

/** Thrown when more guests should sit at a table than it has seats. */
public class TooManyGuestsException extends RuntimeException {
    public TooManyGuestsException(int capacity) {
        super("Der Tisch hat nur " + capacity + (capacity == 1 ? " Platz." : " Plätze."));
    }
}
