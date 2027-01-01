package de.oth.swgigbackend.dining.api;

import de.oth.swgigbackend.dining.application.AccessTokenNotActiveException;
import de.oth.swgigbackend.dining.application.AccessTokenNotFoundException;
import de.oth.swgigbackend.dining.application.SessionEndedException;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/** Turns QR access token business errors into problem details with a message the UI can show. */
@RestControllerAdvice(assignableTypes = TableAccessTokenController.class)
public class AccessTokenErrorHandler {
    @ExceptionHandler(AccessTokenNotFoundException.class)
    public ProblemDetail handleNotFound(RuntimeException exception) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.NOT_FOUND, exception.getMessage());
    }

    @ExceptionHandler({AccessTokenNotActiveException.class, SessionEndedException.class})
    public ProblemDetail handleConflict(RuntimeException exception) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.CONFLICT, exception.getMessage());
    }

    @ExceptionHandler(OptimisticLockingFailureException.class)
    public ProblemDetail handleConcurrentEdit() {
        return ProblemDetail.forStatusAndDetail(HttpStatus.CONFLICT,
                "Der QR-Code wurde gerade von jemand anderem geändert. Bitte neu laden.");
    }
}
