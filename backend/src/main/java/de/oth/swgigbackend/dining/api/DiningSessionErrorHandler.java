package de.oth.swgigbackend.dining.api;

import de.oth.swgigbackend.dining.application.InvalidSessionStatusException;
import de.oth.swgigbackend.dining.application.NoActiveAccessTokenException;
import de.oth.swgigbackend.dining.application.SessionEndedException;
import de.oth.swgigbackend.dining.application.SessionHasOpenWorkException;
import de.oth.swgigbackend.dining.application.SessionHasOrdersException;
import de.oth.swgigbackend.dining.application.SessionNotFoundException;
import de.oth.swgigbackend.dining.application.SessionVersionConflictException;
import de.oth.swgigbackend.dining.application.TableNotAvailableException;
import de.oth.swgigbackend.dining.application.TableOccupiedException;
import de.oth.swgigbackend.dining.application.TooManyGuestsException;
import de.oth.swgigbackend.floor.application.TableNotFoundException;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/** Turns dining session business errors into problem details with a message the UI can show. */
@RestControllerAdvice(assignableTypes = DiningSessionController.class)
public class DiningSessionErrorHandler {
    @ExceptionHandler({SessionNotFoundException.class, TableNotFoundException.class,
            NoActiveAccessTokenException.class})
    public ProblemDetail handleNotFound(RuntimeException exception) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.NOT_FOUND, exception.getMessage());
    }

    @ExceptionHandler({TooManyGuestsException.class, InvalidSessionStatusException.class})
    public ProblemDetail handleBadRequest(RuntimeException exception) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST, exception.getMessage());
    }

    @ExceptionHandler({TableNotAvailableException.class, TableOccupiedException.class, SessionEndedException.class,
            SessionHasOpenWorkException.class, SessionHasOrdersException.class,
            SessionVersionConflictException.class})
    public ProblemDetail handleConflict(RuntimeException exception) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.CONFLICT, exception.getMessage());
    }

    @ExceptionHandler(OptimisticLockingFailureException.class)
    public ProblemDetail handleConcurrentEdit() {
        return ProblemDetail.forStatusAndDetail(HttpStatus.CONFLICT,
                "Die Sitzung wurde gerade von jemand anderem geändert. Bitte neu laden.");
    }
}
