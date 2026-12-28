package de.oth.swgigbackend.menu.application.exception;

public class MenuNotFoundException extends RuntimeException {
    public MenuNotFoundException() {
        super("Menu not found");
    }
}
