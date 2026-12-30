package de.oth.swgigbackend.dining.api;

import de.oth.swgigbackend.dining.domain.DiningSession;
import de.oth.swgigbackend.dining.domain.DiningSession.Status;

import java.time.Instant;
import java.util.UUID;

/** Dining session as returned by the API, with its table and room and its version for edits. */
public record SessionResponse(UUID id, UUID tableId, String tableLabel, UUID roomId, String roomName,
                              int tableCapacity, int guestCount, Status status, Instant openedAt,
                              Instant endedAt, long version) {
    public static SessionResponse from(DiningSession session) {
        var table = session.getTable();
        var room = table.getRoom();
        return new SessionResponse(session.getId(), table.getId(), table.getLabel(), room.getId(), room.getName(),
                table.getCapacity(), session.getGuestCount(), session.getStatus(), session.getOpenedAt(),
                session.getEndedAt(), session.getVersion());
    }
}
