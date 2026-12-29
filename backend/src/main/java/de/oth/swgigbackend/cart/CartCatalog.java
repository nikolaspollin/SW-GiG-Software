package de.oth.swgigbackend.cart;

import de.oth.swgigbackend.allergen.api.AllergenResponse;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Current products, prices and extras the cart is checked against.
 * Will be backed by the product module once the menu is connected.
 */
public interface CartCatalog {
    List<Product> products();

    record Extra(UUID id, String name, BigDecimal surcharge, int maximumQuantity) {}

    record Product(UUID id, String name, BigDecimal price, boolean active, boolean available,
                   Map<UUID, Extra> extras, List<AllergenResponse> allergens) {
        public Product {
            extras = Map.copyOf(extras);
            allergens = List.copyOf(allergens);
        }
    }
}
