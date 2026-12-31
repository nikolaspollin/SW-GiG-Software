package de.oth.swgigbackend.allergen.application;

public class AllergenInUseException extends RuntimeException {
    public AllergenInUseException() {
        super("Allergen is still assigned to a product");
    }
}
