package de.oth.swgigbackend.staff.application;

/** Thrown when the current password does not match while changing it. */
public class WrongPasswordException extends RuntimeException {
    public WrongPasswordException() {
        super("Das aktuelle Passwort ist falsch.");
    }
}
