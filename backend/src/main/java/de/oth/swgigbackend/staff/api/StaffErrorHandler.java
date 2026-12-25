package de.oth.swgigbackend.staff.api;

import de.oth.swgigbackend.staff.application.DuplicateStaffEmailException;
import de.oth.swgigbackend.staff.application.LastManagerException;
import de.oth.swgigbackend.staff.application.PasswordTooLongException;
import de.oth.swgigbackend.staff.application.StaffNotFoundException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/** Turns staff business errors into problem details with a message the UI can show. */
@RestControllerAdvice(assignableTypes = StaffController.class)
public class StaffErrorHandler {
    @ExceptionHandler(StaffNotFoundException.class)
    public ProblemDetail handleNotFound(StaffNotFoundException exception) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.NOT_FOUND, exception.getMessage());
    }

    @ExceptionHandler(PasswordTooLongException.class)
    public ProblemDetail handleBadRequest(PasswordTooLongException exception) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST, exception.getMessage());
    }

    @ExceptionHandler({DuplicateStaffEmailException.class, LastManagerException.class})
    public ProblemDetail handleConflict(RuntimeException exception) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.CONFLICT, exception.getMessage());
    }

    // The unique email constraint still catches two concurrent requests that both passed the service check.
    @ExceptionHandler(DataIntegrityViolationException.class)
    public ProblemDetail handleDataConflict() {
        return ProblemDetail.forStatusAndDetail(HttpStatus.CONFLICT, new DuplicateStaffEmailException().getMessage());
    }
}
