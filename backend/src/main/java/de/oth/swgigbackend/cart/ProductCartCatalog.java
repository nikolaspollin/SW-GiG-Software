package de.oth.swgigbackend.cart;

import de.oth.swgigbackend.menu.domain.LifecycleStatus;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Map;

/**
 * Reads the cart's products from the product module. Guests can only order products
 * that are active in an active category. Extras follow with US13.
 */
@Component
class ProductCartCatalog implements CartCatalog {
    private final CatalogProductRepository products;

    ProductCartCatalog(CatalogProductRepository products) {
        this.products = products;
    }

    @Override
    @Transactional(readOnly = true)
    public List<Product> products() {
        return products.findAllWithCategory().stream()
                .map(ProductCartCatalog::toCartProduct)
                .toList();
    }

    // Inside this class "Product" is the cart's record, so the entity needs its full name.
    private static Product toCartProduct(de.oth.swgigbackend.product.domain.Product product) {
        boolean active = product.getLifecycleStatus() == LifecycleStatus.ACTIVE
                && product.getCategory().getLifecycleStatus() == LifecycleStatus.ACTIVE;
        return new Product(product.getId(), product.getName(), product.getPrice(), active,
                product.isAvailable(), Map.of());
    }
}
