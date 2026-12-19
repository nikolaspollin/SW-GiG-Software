package de.oth.swgigbackend.staff.application;

/** Thrown when no staff member exists for the given id. */
public class StaffNotFoundException extends RuntimeException {
    public StaffNotFoundException() {
        super("Die Person wurde nicht gefunden.");
    }
}
