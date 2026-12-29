package de.oth.swgigbackend.menu.application.exception;

public class MenuCategoryConflictException extends RuntimeException {
    public MenuCategoryConflictException(String message) {
        super(message);
    }
}
