package de.oth.swgigbackend.staff.application;

/** Thrown when another staff account already uses the email address. */
public class DuplicateStaffEmailException extends RuntimeException {
    public DuplicateStaffEmailException() {
        super("Diese E-Mail-Adresse wird bereits verwendet.");
    }
}
