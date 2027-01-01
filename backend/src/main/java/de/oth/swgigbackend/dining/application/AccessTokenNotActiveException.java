package de.oth.swgigbackend.dining.application;

/** Thrown when the QR image of a revoked or expired code is requested. */
public class AccessTokenNotActiveException extends RuntimeException {
    public AccessTokenNotActiveException() {
        super("Der QR-Code ist nicht mehr gültig.");
    }
}
