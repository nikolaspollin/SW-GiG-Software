package de.oth.swgigbackend.menu.application;

public class MenuCategoryNotFoundException extends RuntimeException {
    public MenuCategoryNotFoundException() {
        super("Menu category assignment not found");
    }
}
