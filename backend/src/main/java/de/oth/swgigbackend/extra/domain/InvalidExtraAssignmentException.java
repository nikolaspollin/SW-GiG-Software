package de.oth.swgigbackend.extra.domain;

public class InvalidExtraAssignmentException extends RuntimeException {
    public InvalidExtraAssignmentException() {
        super("Extra IDs must be unique and belong to the product or category being edited");
    }
}
