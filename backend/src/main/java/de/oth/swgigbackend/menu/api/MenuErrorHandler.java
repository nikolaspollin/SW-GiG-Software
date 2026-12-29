package de.oth.swgigbackend.menu.api;

import de.oth.swgigbackend.category.application.CategoryNotFoundException;
import de.oth.swgigbackend.menu.application.exception.ArchivedMenuException;
import de.oth.swgigbackend.menu.application.exception.InvalidServingDaysException;
import de.oth.swgigbackend.menu.application.exception.MenuCategoryConflictException;
import de.oth.swgigbackend.menu.application.exception.MenuCategoryNotFoundException;
import de.oth.swgigbackend.menu.application.exception.MenuNotFoundException;
import de.oth.swgigbackend.menu.application.exception.ServingWindowOverlapException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

@RestControllerAdvice(assignableTypes = MenuController.class)
public class MenuErrorHandler {

    @ExceptionHandler(ServingWindowOverlapException.class)
    public ProblemDetail handleServingWindowOverlap(ServingWindowOverlapException exception) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.CONFLICT, exception.getMessage());
    }

    @ExceptionHandler({MenuNotFoundException.class, MenuCategoryNotFoundException.class, CategoryNotFoundException.class})
    public ProblemDetail handleNotFound(RuntimeException exception) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.NOT_FOUND, exception.getMessage());
    }

    @ExceptionHandler({ArchivedMenuException.class, MenuCategoryConflictException.class})
    public ProblemDetail handleConflict(RuntimeException exception) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.CONFLICT, exception.getMessage());
    }

    @ExceptionHandler(InvalidServingDaysException.class)
    public ProblemDetail handleInvalidServingDays(InvalidServingDaysException exception) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.INTERNAL_SERVER_ERROR, exception.getMessage());
    }
}
