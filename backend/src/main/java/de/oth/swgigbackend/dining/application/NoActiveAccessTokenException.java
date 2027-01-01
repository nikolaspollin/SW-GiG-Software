package de.oth.swgigbackend.dining.application;

/** Thrown when an open session has no valid QR code, because its last one was revoked. */
public class NoActiveAccessTokenException extends RuntimeException {
    public NoActiveAccessTokenException() {
        super("Die Sitzung hat gerade keinen gültigen QR-Code. Erzeuge einen neuen.");
    }
}
