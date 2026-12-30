package de.oth.swgigbackend.floor.api;

import de.oth.swgigbackend.floor.domain.DiningTable;

import java.util.UUID;

/** Table as returned by the API, with the id and name of its room and its version for edits. */
public record TableResponse(UUID id, UUID roomId, String roomName, String label, int capacity, boolean active,
                            long version) {
    public static TableResponse from(DiningTable table) {
        var room = table.getRoom();
        return new TableResponse(table.getId(), room.getId(), room.getName(), table.getLabel(), table.getCapacity(),
                table.isActive(), table.getVersion());
    }
}
