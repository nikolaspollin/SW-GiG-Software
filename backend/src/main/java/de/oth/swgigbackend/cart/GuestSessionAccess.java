package de.oth.swgigbackend.cart;

import java.util.UUID;

/**
 * Resolves a guest's access token to the open dining session of their table.
 * Will be backed by the guest login once it exists.
 */
public interface GuestSessionAccess {
    UUID requireOpenSession(String bearerToken);
}
