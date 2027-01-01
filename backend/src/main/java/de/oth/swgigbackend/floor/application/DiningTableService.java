package de.oth.swgigbackend.floor.application;

import de.oth.swgigbackend.dining.application.DiningSessionService;
import de.oth.swgigbackend.floor.api.TableRequest;
import de.oth.swgigbackend.floor.api.TableResponse;
import de.oth.swgigbackend.floor.api.TableUpdateRequest;
import de.oth.swgigbackend.floor.domain.DiningTable;
import de.oth.swgigbackend.floor.domain.Room;
import de.oth.swgigbackend.floor.persistence.DiningTableRepository;
import de.oth.swgigbackend.floor.persistence.RoomRepository;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.UUID;

/** Lets managers create, edit, retire and search the tables of a room. */
@Service
public class DiningTableService {
    private final DiningTableRepository tableRepository;
    private final RoomRepository roomRepository;
    private final DiningSessionService sessionService;

    public DiningTableService(DiningTableRepository tableRepository, RoomRepository roomRepository,
                              DiningSessionService sessionService) {
        this.tableRepository = tableRepository;
        this.roomRepository = roomRepository;
        this.sessionService = sessionService;
    }

    @Transactional(readOnly = true)
    public List<TableResponse> getTablesOfRoom(UUID roomId) {
        if (!roomRepository.existsById(roomId))
            throw new RoomNotFoundException();
        var sort = Sort.by(Sort.Order.asc("label").ignoreCase());
        return tableRepository.findAllByRoomId(roomId, sort).stream().map(TableResponse::from).toList();
    }

    @Transactional(readOnly = true)
    public TableResponse getTable(UUID roomId, UUID tableId) {
        return TableResponse.from(requireTable(roomId, tableId));
    }

    @Transactional(readOnly = true)
    public Page<TableResponse> search(UUID roomId, Integer minCapacity, Boolean active, Pageable pageable) {
        return tableRepository.search(roomId, minCapacity, active, pageable).map(TableResponse::from);
    }

    @Transactional
    public TableResponse createTable(UUID roomId, TableRequest request) {
        var room = lockRoom(roomId);
        if (!room.isActive())
            throw new RetiredRoomException();
        var label = request.label().strip();
        if (tableRepository.existsByRoomIdAndLabelIgnoreCase(roomId, label))
            throw new DuplicateTableLabelException();

        var table = new DiningTable(room, label, request.capacity());
        table.setActive(request.active());
        return TableResponse.from(tableRepository.save(table));
    }

    @Transactional
    public TableResponse updateTable(UUID roomId, UUID tableId, TableUpdateRequest request) {
        // Locks the room first, so retiring the room cannot run between the check and the change.
        var room = lockRoom(roomId);
        var table = requireTable(roomId, tableId);
        if (table.getVersion() != request.version())
            throw new VersionConflictException();
        var label = request.label().strip();
        if (tableRepository.existsByRoomIdAndLabelIgnoreCaseAndIdNot(roomId, label, tableId))
            throw new DuplicateTableLabelException();
        if (request.active() && !table.isActive() && !room.isActive())
            throw new RetiredRoomException();
        if (!request.active() && table.isActive())
            requireNoOpenSession(table);
        if (request.capacity() < table.getCapacity())
            requireSeatsForGuests(table, request.capacity());

        table.update(label, request.capacity());
        table.setActive(request.active());
        // Flush now so the response carries the new version and constraint violations are mapped here.
        tableRepository.flush();
        return TableResponse.from(table);
    }

    // Retiring instead of deleting keeps past sessions and orders linked to the table.
    @Transactional
    public void retireTable(UUID roomId, UUID tableId) {
        var table = requireTable(roomId, tableId);
        requireNoOpenSession(table);
        table.setActive(false);
    }

    private void requireNoOpenSession(DiningTable table) {
        // Locks the table like opening a session does, so retiring and seating guests cannot overlap.
        tableRepository.findByIdForUpdate(table.getId());
        if (sessionService.hasOpenSession(table.getId()))
            throw new TableInUseException();
    }

    private void requireSeatsForGuests(DiningTable table, int capacity) {
        // Same table lock as changing the guest count, so both checks see each other's result.
        tableRepository.findByIdForUpdate(table.getId());
        var seatedGuests = sessionService.seatedGuests(table.getId());
        if (capacity < seatedGuests)
            throw new SeatsBelowGuestsException(seatedGuests);
    }

    private DiningTable requireTable(UUID roomId, UUID tableId) {
        // A table is only found through its own room, so a wrong room in the URL gives 404.
        return tableRepository.findByIdAndRoomId(tableId, roomId).orElseThrow(TableNotFoundException::new);
    }

    private Room lockRoom(UUID roomId) {
        return roomRepository.findByIdForUpdate(roomId).orElseThrow(RoomNotFoundException::new);
    }
}
