package de.oth.swgigbackend.staff.application;

/** Thrown when a password is longer than the 72 bytes BCrypt can hash. */
public class PasswordTooLongException extends RuntimeException {
    public PasswordTooLongException() {
        super("Das Passwort ist zu lang.");
    }
}
