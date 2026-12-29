package de.oth.swgigbackend.allergen.api;

import de.oth.swgigbackend.allergen.application.AllergenInUseException;
import de.oth.swgigbackend.allergen.application.AllergenNotFoundException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

@RestControllerAdvice(assignableTypes = AllergenController.class)
public class AllergenErrorHandler {
    @ExceptionHandler(AllergenNotFoundException.class)
    public ProblemDetail handleNotFound(AllergenNotFoundException exception) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.NOT_FOUND, exception.getMessage());
    }

    @ExceptionHandler(AllergenInUseException.class)
    public ProblemDetail handleInUse(AllergenInUseException exception) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.CONFLICT, exception.getMessage());
    }

    @ExceptionHandler(DataIntegrityViolationException.class)
    public ProblemDetail handleDataConflict() {
        return ProblemDetail.forStatusAndDetail(HttpStatus.CONFLICT, "Ein Allergen mit diesem Namen existiert bereits.");
    }
}
