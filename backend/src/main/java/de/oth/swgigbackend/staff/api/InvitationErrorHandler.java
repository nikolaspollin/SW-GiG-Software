package de.oth.swgigbackend.staff.api;

import de.oth.swgigbackend.staff.application.InvalidInvitationException;
import de.oth.swgigbackend.staff.application.PasswordTooLongException;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/** Turns invitation errors into problem details with a message the UI can show. */
@RestControllerAdvice(assignableTypes = InvitationController.class)
public class InvitationErrorHandler {
    @ExceptionHandler(InvalidInvitationException.class)
    public ProblemDetail handleNotFound(InvalidInvitationException exception) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.NOT_FOUND, exception.getMessage());
    }

    @ExceptionHandler(PasswordTooLongException.class)
    public ProblemDetail handleBadRequest(PasswordTooLongException exception) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST, exception.getMessage());
    }

    // A manager changed the account at the same moment; nothing was saved, so trying again is safe.
    @ExceptionHandler(OptimisticLockingFailureException.class)
    public ProblemDetail handleConcurrentEdit() {
        return ProblemDetail.forStatusAndDetail(HttpStatus.CONFLICT,
                "Das Konto wurde gerade geändert. Bitte versuche es noch einmal.");
    }
}
