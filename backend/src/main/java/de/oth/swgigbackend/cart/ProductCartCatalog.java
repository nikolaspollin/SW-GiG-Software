package de.oth.swgigbackend.cart;

import de.oth.swgigbackend.product.application.ProductService;
import org.springframework.stereotype.Component;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.UUID;

/** Adapts the product catalog for the cart. */
@Component
class ProductCartCatalog implements CartCatalog {
    private final ProductService productService;

    ProductCartCatalog(ProductService productService) {
        this.productService = productService;
    }

    @Override
    public List<Product> products() {
        return productService.getCatalogProducts().stream()
                .map(product -> {
                    var extras = new LinkedHashMap<UUID, Extra>();
                    product.extras().forEach(extra -> extras.put(extra.id(),
                            new Extra(extra.id(), extra.name(), extra.surcharge(), extra.maximumQuantity())));
                    return new Product(product.id(), product.name(), product.price(),
                            product.active(), product.available(), extras, product.allergens());
                })
                .toList();
    }
}
