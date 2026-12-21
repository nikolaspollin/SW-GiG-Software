package de.oth.swgigbackend.dining.application;

import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

/** Thrown when a guest presents an unknown or revoked QR token or one of a visit that has ended. */
// Carries its HTTP status itself, because the guest features of other team members call the check.
public class InvalidGuestAccessException extends ResponseStatusException {
    public InvalidGuestAccessException() {
        super(HttpStatus.UNAUTHORIZED, "Der QR-Code gilt nicht mehr. Bitte wende dich an den Service.");
    }
}
