package de.oth.swgigbackend.cart;

import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import java.util.UUID;

/**
 * Resolves a guest's access token to the open dining session of their table.
 * Will be backed by the guest login once it exists.
 */
public interface GuestSessionAccess {
    String BEARER_PREFIX = "Bearer ";

    GuestSession requireOpenSession(String bearerToken);

    record GuestSession(UUID id, String tableName) {}

    /** Reads the guest's token from an {@code Authorization: Bearer <token>} header. */
    static String bearerToken(String authorizationHeader) {
        if (authorizationHeader == null || !authorizationHeader.startsWith(BEARER_PREFIX)
                || authorizationHeader.substring(BEARER_PREFIX.length()).isBlank()) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "A valid guest access token is required.");
        }
        return authorizationHeader.substring(BEARER_PREFIX.length());
    }
}
