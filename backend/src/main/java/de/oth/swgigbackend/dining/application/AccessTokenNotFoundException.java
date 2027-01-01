package de.oth.swgigbackend.dining.application;

/** Thrown when no QR access token exists with the requested id. */
public class AccessTokenNotFoundException extends RuntimeException {
    public AccessTokenNotFoundException() {
        super("Der QR-Code wurde nicht gefunden.");
    }
}
