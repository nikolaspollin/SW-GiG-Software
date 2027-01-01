package de.oth.swgigbackend.staff.application;

/** Thrown when an edit is based on an outdated version of a staff account. */
public class StaffVersionConflictException extends RuntimeException {
    public StaffVersionConflictException() {
        super("Das Konto wurde gerade von jemand anderem geändert. Bitte neu laden.");
    }
}
