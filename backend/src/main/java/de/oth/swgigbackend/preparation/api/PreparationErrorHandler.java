package de.oth.swgigbackend.preparation.api;

import de.oth.swgigbackend.preparation.domain.PreparationTicket;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.server.ResponseStatusException;

@RestControllerAdvice(basePackageClasses = PreparationTicketController.class)
class PreparationErrorHandler {
    @ExceptionHandler(ResponseStatusException.class)
    ProblemDetail handleStatus(ResponseStatusException exception) {
        return exception.getBody();
    }

    @ExceptionHandler(PreparationTicket.InvalidChange.class)
    ProblemDetail handleInvalidChange(PreparationTicket.InvalidChange exception) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.CONFLICT, exception.getMessage());
    }
}
