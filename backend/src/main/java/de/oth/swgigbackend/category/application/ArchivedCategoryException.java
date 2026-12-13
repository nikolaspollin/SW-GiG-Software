package de.oth.swgigbackend.category.application;

public class ArchivedCategoryException extends RuntimeException {
    public ArchivedCategoryException() {
        this("Category cannot be created or updated in archived state");
    }

    public ArchivedCategoryException(String message) {
        super(message);
    }
}
