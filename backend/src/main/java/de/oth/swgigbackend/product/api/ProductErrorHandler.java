package de.oth.swgigbackend.product.api;

import de.oth.swgigbackend.allergen.application.AllergenNotFoundException;
import de.oth.swgigbackend.category.application.ArchivedCategoryException;
import de.oth.swgigbackend.category.application.CategoryNotFoundException;
import de.oth.swgigbackend.extra.domain.InvalidExtraAssignmentException;
import de.oth.swgigbackend.product.application.ArchivedProductException;
import de.oth.swgigbackend.product.application.InactiveProductException;
import de.oth.swgigbackend.product.application.ProductNotFoundException;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

@RestControllerAdvice(assignableTypes = ProductController.class)
public class ProductErrorHandler {
    @ExceptionHandler({ProductNotFoundException.class, CategoryNotFoundException.class, AllergenNotFoundException.class})
    public ProblemDetail handleNotFound(RuntimeException exception) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.NOT_FOUND, exception.getMessage());
    }

    @ExceptionHandler({ArchivedProductException.class, ArchivedCategoryException.class, InactiveProductException.class,
            InvalidExtraAssignmentException.class})
    public ProblemDetail handleConflict(RuntimeException exception) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.CONFLICT, exception.getMessage());
    }

    @ExceptionHandler(OptimisticLockingFailureException.class)
    public ProblemDetail handleConcurrentEdit() {
        return ProblemDetail.forStatusAndDetail(HttpStatus.CONFLICT, "Product was changed by another request");
    }
}
