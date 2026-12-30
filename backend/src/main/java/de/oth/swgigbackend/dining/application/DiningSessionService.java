package de.oth.swgigbackend.dining.application;

import de.oth.swgigbackend.dining.api.SessionOpenRequest;
import de.oth.swgigbackend.dining.api.SessionResponse;
import de.oth.swgigbackend.dining.api.SessionUpdateRequest;
import de.oth.swgigbackend.dining.domain.DiningSession;
import de.oth.swgigbackend.dining.domain.DiningSession.Status;
import de.oth.swgigbackend.dining.persistence.DiningSessionRepository;
import de.oth.swgigbackend.floor.application.TableNotFoundException;
import de.oth.swgigbackend.floor.domain.DiningTable;
import de.oth.swgigbackend.floor.persistence.DiningTableRepository;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.UUID;

/** Lets service staff open, change, close, cancel and search the dining sessions of the tables. */
@Service
public class DiningSessionService {
    private final DiningSessionRepository sessionRepository;
    private final DiningTableRepository tableRepository;
    private final TableAccessTokenService tokenService;

    public DiningSessionService(DiningSessionRepository sessionRepository, DiningTableRepository tableRepository,
                                TableAccessTokenService tokenService) {
        this.sessionRepository = sessionRepository;
        this.tableRepository = tableRepository;
        this.tokenService = tokenService;
    }

    @Transactional(readOnly = true)
    public SessionResponse getSession(UUID id) {
        return SessionResponse.from(requireSession(id));
    }

    // A day means the restaurant's local day, so the search matches what the staff sees on the clock.
    @Transactional(readOnly = true)
    public Page<SessionResponse> search(UUID roomId, UUID tableId, Status status, LocalDate openedOn,
                                        Pageable pageable) {
        var zone = ZoneId.systemDefault();
        var from = openedOn == null ? null : openedOn.atStartOfDay(zone).toInstant();
        var until = openedOn == null ? null : openedOn.plusDays(1).atStartOfDay(zone).toInstant();
        return sessionRepository.search(roomId, tableId, status, from, until, pageable).map(SessionResponse::from);
    }

    @Transactional
    public SessionResponse open(SessionOpenRequest request) {
        // The table lock makes a second, simultaneous opening wait and then see the first session.
        var table = tableRepository.findByIdForUpdate(request.tableId()).orElseThrow(TableNotFoundException::new);
        if (!table.isActive() || !table.getRoom().isActive())
            throw new TableNotAvailableException();
        if (sessionRepository.existsByTableIdAndStatus(table.getId(), Status.OPEN))
            throw new TableOccupiedException();
        requireSeats(table, request.guestCount());
        var session = sessionRepository.save(new DiningSession(table, request.guestCount(), Instant.now()));
        // Every visit gets its own code, so earlier guests cannot order on this table's bill.
        tokenService.issueFirst(session);
        return SessionResponse.from(session);
    }

    @Transactional
    public SessionResponse changeGuestCount(UUID id, SessionUpdateRequest request) {
        // Loads the session without its table, so the seats are read only after the table is locked.
        var session = sessionRepository.findById(id).orElseThrow(SessionNotFoundException::new);
        if (!session.isOpen())
            throw new SessionEndedException();
        if (session.getVersion() != request.version())
            throw new SessionVersionConflictException();
        // The lock keeps a manager from removing seats between this check and the change.
        var table = tableRepository.findByIdForUpdate(session.getTable().getId())
                .orElseThrow(TableNotFoundException::new);
        requireSeats(table, request.guestCount());
        session.changeGuestCount(request.guestCount());
        // Flush now so the response carries the new version.
        sessionRepository.flush();
        return SessionResponse.from(session);
    }

    @Transactional
    public SessionResponse end(UUID id, Status status) {
        if (status == Status.OPEN)
            throw new InvalidSessionStatusException();
        var session = requireOpenSession(id);
        if (status == Status.CLOSED && hasOpenWork(session))
            throw new SessionHasOpenWorkException();
        // Cancelling is meant for sessions opened by mistake; with orders the history must stay a normal visit.
        if (status == Status.CANCELLED && hasSubmittedOrders(session))
            throw new SessionHasOrdersException();
        session.end(status, Instant.now());
        return SessionResponse.from(session);
    }

    /** Tells the floor feature whether a table is in use and must not be retired. */
    @Transactional(readOnly = true)
    public boolean hasOpenSession(UUID tableId) {
        return sessionRepository.existsByTableIdAndStatus(tableId, Status.OPEN);
    }

    /** Tells the floor feature how many guests sit at a table right now, 0 if it is free. */
    @Transactional(readOnly = true)
    public int seatedGuests(UUID tableId) {
        return sessionRepository.findFirstByTableIdAndStatus(tableId, Status.OPEN)
                .map(DiningSession::getGuestCount).orElse(0);
    }

    // Not connected to orders (US19) and bills yet, so both checks never block. They plug in here.
    private boolean hasOpenWork(DiningSession session) {
        return false;
    }

    private boolean hasSubmittedOrders(DiningSession session) {
        return false;
    }

    private void requireSeats(DiningTable table, int guestCount) {
        if (guestCount > table.getCapacity())
            throw new TooManyGuestsException(table.getCapacity());
    }

    private DiningSession requireOpenSession(UUID id) {
        var session = requireSession(id);
        if (!session.isOpen())
            throw new SessionEndedException();
        return session;
    }

    private DiningSession requireSession(UUID id) {
        return sessionRepository.findWithTableById(id).orElseThrow(SessionNotFoundException::new);
    }
}
