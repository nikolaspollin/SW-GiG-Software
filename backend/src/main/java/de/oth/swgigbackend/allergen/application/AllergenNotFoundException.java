package de.oth.swgigbackend.allergen.application;

public class AllergenNotFoundException extends RuntimeException {
    public AllergenNotFoundException() {
        super("Allergen nicht gefunden.");
    }
}
