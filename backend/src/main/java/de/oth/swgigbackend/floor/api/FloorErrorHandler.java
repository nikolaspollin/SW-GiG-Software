package de.oth.swgigbackend.floor.api;

import de.oth.swgigbackend.floor.application.DuplicateRoomNameException;
import de.oth.swgigbackend.floor.application.DuplicateTableLabelException;
import de.oth.swgigbackend.floor.application.RetiredRoomException;
import de.oth.swgigbackend.floor.application.RoomHasActiveTablesException;
import de.oth.swgigbackend.floor.application.RoomNotFoundException;
import de.oth.swgigbackend.floor.application.SeatsBelowGuestsException;
import de.oth.swgigbackend.floor.application.TableInUseException;
import de.oth.swgigbackend.floor.application.TableNotFoundException;
import de.oth.swgigbackend.floor.application.VersionConflictException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/** Turns room and table business errors into problem details with a message the UI can show. */
@RestControllerAdvice(assignableTypes = {RoomController.class, DiningTableController.class})
public class FloorErrorHandler {
    @ExceptionHandler({RoomNotFoundException.class, TableNotFoundException.class})
    public ProblemDetail handleNotFound(RuntimeException exception) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.NOT_FOUND, exception.getMessage());
    }

    @ExceptionHandler({DuplicateRoomNameException.class, DuplicateTableLabelException.class,
            RoomHasActiveTablesException.class, RetiredRoomException.class, TableInUseException.class,
            VersionConflictException.class, SeatsBelowGuestsException.class})
    public ProblemDetail handleConflict(RuntimeException exception) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.CONFLICT, exception.getMessage());
    }

    // The unique constraints still catch two concurrent requests that both passed the service check.
    @ExceptionHandler(DataIntegrityViolationException.class)
    public ProblemDetail handleDataConflict() {
        return ProblemDetail.forStatusAndDetail(HttpStatus.CONFLICT,
                "Der Name oder die Bezeichnung wurde gerade schon vergeben.");
    }

    @ExceptionHandler(OptimisticLockingFailureException.class)
    public ProblemDetail handleConcurrentEdit() {
        return ProblemDetail.forStatusAndDetail(HttpStatus.CONFLICT,
                "Der Eintrag wurde gerade von jemand anderem geändert. Bitte neu laden.");
    }
}
