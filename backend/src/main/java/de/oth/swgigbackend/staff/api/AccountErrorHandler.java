package de.oth.swgigbackend.staff.api;

import de.oth.swgigbackend.staff.application.PasswordTooLongException;
import de.oth.swgigbackend.staff.application.WrongPasswordException;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/** Turns errors of the own account into problem details with a message the UI can show. */
@RestControllerAdvice(assignableTypes = AccountController.class)
public class AccountErrorHandler {
    // Not 401: the person is still signed in, only the typed password is wrong.
    @ExceptionHandler({WrongPasswordException.class, PasswordTooLongException.class})
    public ProblemDetail handleBadRequest(RuntimeException exception) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST, exception.getMessage());
    }

    // A manager changed the account at the same moment; nothing was saved, so trying again is safe.
    @ExceptionHandler(OptimisticLockingFailureException.class)
    public ProblemDetail handleConcurrentEdit() {
        return ProblemDetail.forStatusAndDetail(HttpStatus.CONFLICT,
                "Das Konto wurde gerade geändert. Bitte versuche es noch einmal.");
    }
}
