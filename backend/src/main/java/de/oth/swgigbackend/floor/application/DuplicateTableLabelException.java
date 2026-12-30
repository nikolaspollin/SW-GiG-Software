package de.oth.swgigbackend.floor.application;

/** Thrown when another table in the same room already uses the label. */
public class DuplicateTableLabelException extends RuntimeException {
    public DuplicateTableLabelException() {
        super("In diesem Raum gibt es schon einen Tisch mit dieser Bezeichnung.");
    }
}
