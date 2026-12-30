package de.oth.swgigbackend.floor.application;

import de.oth.swgigbackend.floor.api.RoomRequest;
import de.oth.swgigbackend.floor.api.RoomResponse;
import de.oth.swgigbackend.floor.api.RoomUpdateRequest;
import de.oth.swgigbackend.floor.domain.Room;
import de.oth.swgigbackend.floor.persistence.DiningTableRepository;
import de.oth.swgigbackend.floor.persistence.RoomRepository;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.UUID;

/** Lets managers create, edit, retire and list the rooms of the restaurant. */
@Service
public class RoomService {
    private final RoomRepository roomRepository;
    private final DiningTableRepository tableRepository;

    public RoomService(RoomRepository roomRepository, DiningTableRepository tableRepository) {
        this.roomRepository = roomRepository;
        this.tableRepository = tableRepository;
    }

    @Transactional(readOnly = true)
    public List<RoomResponse> getRooms(Boolean active) {
        var sort = Sort.by(Sort.Order.asc("name").ignoreCase());
        return roomRepository.findAllByActive(active, sort).stream().map(RoomResponse::from).toList();
    }

    @Transactional(readOnly = true)
    public RoomResponse getRoom(UUID roomId) {
        return RoomResponse.from(roomRepository.findById(roomId).orElseThrow(RoomNotFoundException::new));
    }

    @Transactional
    public RoomResponse createRoom(RoomRequest request) {
        var name = request.name().strip();
        if (roomRepository.existsByNameIgnoreCase(name))
            throw new DuplicateRoomNameException();

        var room = new Room(name, blankToNull(request.description()));
        room.setActive(request.active());
        return RoomResponse.from(roomRepository.save(room));
    }

    @Transactional
    public RoomResponse updateRoom(UUID roomId, RoomUpdateRequest request) {
        var room = lockRoom(roomId);
        if (room.getVersion() != request.version())
            throw new VersionConflictException();
        var name = request.name().strip();
        if (roomRepository.existsByNameIgnoreCaseAndIdNot(name, roomId))
            throw new DuplicateRoomNameException();
        if (room.isActive() && !request.active())
            requireNoActiveTables(room);

        room.update(name, blankToNull(request.description()));
        room.setActive(request.active());
        // Flush now so the response carries the new version and constraint violations are mapped here.
        roomRepository.flush();
        return RoomResponse.from(room);
    }

    // Retiring instead of deleting keeps the tables and their later sessions and orders linked to the room.
    @Transactional
    public void retireRoom(UUID roomId) {
        var room = lockRoom(roomId);
        requireNoActiveTables(room);
        room.setActive(false);
    }

    // A retired room must not keep tables that guests could still be seated at.
    private void requireNoActiveTables(Room room) {
        if (tableRepository.existsByRoomIdAndActiveTrue(room.getId()))
            throw new RoomHasActiveTablesException();
    }

    private Room lockRoom(UUID roomId) {
        return roomRepository.findByIdForUpdate(roomId).orElseThrow(RoomNotFoundException::new);
    }

    private static String blankToNull(String text) {
        return text == null || text.isBlank() ? null : text.strip();
    }
}
