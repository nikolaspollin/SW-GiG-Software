package de.oth.swgigbackend.order;

import de.oth.swgigbackend.cart.CartChangedException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.dao.PessimisticLockingFailureException;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.server.ResponseStatusException;

@RestControllerAdvice(assignableTypes = {OrderController.class, ServiceOrderController.class})
class OrderErrorHandler {
    @ExceptionHandler(ResponseStatusException.class)
    ResponseEntity<ProblemDetail> handleStatus(ResponseStatusException exception) {
        return ResponseEntity.status(exception.getStatusCode())
                .cacheControl(CacheControl.noStore())
                .body(exception.getBody());
    }

    @ExceptionHandler({MethodArgumentNotValidException.class, HttpMessageNotReadableException.class,
            MethodArgumentTypeMismatchException.class})
    ResponseEntity<ProblemDetail> handleInvalidInput() {
        return problem(HttpStatus.BAD_REQUEST,
                "Send the order with a submission key (UUID) and the cart version you confirmed. "
                        + "A receipt needs a valid email address, a reply 1 to 500 characters.");
    }

    // Nothing is ordered. The guest checks the current cart and confirms it again.
    @ExceptionHandler(CartChangedException.class)
    ResponseEntity<ProblemDetail> handleChangedCart(CartChangedException exception) {
        var response = problem(HttpStatus.CONFLICT,
                "Your cart changed since you last saw it. Check it and place your order again.");
        response.getBody().setProperty("cart", exception.currentCart());
        return response;
    }

    // Another device of the same table is submitting right now.
    @ExceptionHandler({DataIntegrityViolationException.class, PessimisticLockingFailureException.class})
    ResponseEntity<ProblemDetail> handleConcurrentSubmission() {
        return problem(HttpStatus.CONFLICT, "Your table is already placing an order. Please try again.");
    }

    // Another guest or our staff changed the same question at this moment.
    @ExceptionHandler(OptimisticLockingFailureException.class)
    ResponseEntity<ProblemDetail> handleConcurrentReply() {
        return problem(HttpStatus.CONFLICT, "This question was just changed. Refresh and try again.");
    }

    private static ResponseEntity<ProblemDetail> problem(HttpStatusCode status, String detail) {
        return ResponseEntity.status(status)
                .cacheControl(CacheControl.noStore())
                .body(ProblemDetail.forStatusAndDetail(status, detail));
    }
}
