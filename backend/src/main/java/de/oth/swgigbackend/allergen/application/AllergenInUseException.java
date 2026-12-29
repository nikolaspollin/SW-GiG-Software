package de.oth.swgigbackend.allergen.application;

public class AllergenInUseException extends RuntimeException {
    public AllergenInUseException() {
        super("Dieses Allergen ist noch einem Produkt zugeordnet.");
    }
}
