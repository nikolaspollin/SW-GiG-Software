package de.oth.swgigbackend.cart;

/**
 * The cart is no longer the version the guest confirmed, for example because someone else
 * at the table changed it or a price changed. Carries the current cart so it can be shown again.
 */
public class CartChangedException extends RuntimeException {
    private final transient CartDtos.DraftView currentCart;

    CartChangedException(CartDtos.DraftView currentCart) {
        super("The cart changed since the guest confirmed it.");
        this.currentCart = currentCart;
    }

    public CartDtos.DraftView currentCart() {
        return currentCart;
    }
}
