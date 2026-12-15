package de.oth.swgigbackend.product.application;

public class ArchivedProductException extends RuntimeException {
    public ArchivedProductException() {
        super("Product cannot be created or updated in archived state");
    }
}
