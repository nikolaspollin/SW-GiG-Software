package de.oth.swgigbackend.dining.api;

import de.oth.swgigbackend.dining.domain.TableAccessToken;
import de.oth.swgigbackend.dining.domain.TableAccessToken.State;

import java.time.Instant;
import java.util.UUID;

/** QR access token as shown to staff; the guest link is only included while the token is valid. */
public record AccessTokenResponse(UUID id, UUID sessionId, UUID tableId, String tableLabel, UUID roomId,
                                  String roomName, State state, String link, Instant createdAt,
                                  Instant revokedAt) {
    public static AccessTokenResponse from(TableAccessToken token, String guestUrl) {
        var table = token.getTable();
        var room = table.getRoom();
        var state = token.getState();
        var link = state == State.ACTIVE ? guestLink(guestUrl, token.getValue()) : null;
        return new AccessTokenResponse(token.getId(), token.getSession().getId(), table.getId(), table.getLabel(),
                room.getId(), room.getName(), state, link, token.getCreatedAt(), token.getRevokedAt());
    }

    // The guest page reads the token from the fragment, which the browser never sends to a server or proxy.
    public static String guestLink(String guestUrl, String tokenValue) {
        return guestUrl + "#access=" + tokenValue;
    }
}
