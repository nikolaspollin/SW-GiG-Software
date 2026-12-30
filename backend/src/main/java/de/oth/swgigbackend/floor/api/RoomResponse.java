package de.oth.swgigbackend.floor.api;

import de.oth.swgigbackend.floor.domain.DiningTable;
import de.oth.swgigbackend.floor.domain.Room;

import java.util.UUID;

/** Room as returned by the API, with the number of its active tables and its version for edits. */
public record RoomResponse(UUID id, String name, String description, boolean active, long activeTables, long version) {
    public static RoomResponse from(Room room) {
        long activeTables = room.getTables().stream().filter(DiningTable::isActive).count();
        return new RoomResponse(room.getId(), room.getName(), room.getDescription(), room.isActive(), activeTables,
                room.getVersion());
    }
}
