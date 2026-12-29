package de.oth.swgigbackend.product.application;

public class InactiveProductException extends RuntimeException {
    public InactiveProductException() {
        super("Availability can only be changed for active products");
    }
}
