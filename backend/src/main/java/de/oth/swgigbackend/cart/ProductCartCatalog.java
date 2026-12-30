package de.oth.swgigbackend.cart;

import de.oth.swgigbackend.product.application.ProductService;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.stream.Collectors;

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
                    var extras = product.extras().stream().collect(Collectors.toMap(extra -> extra.id(),
                            extra -> new Extra(extra.id(), extra.name(), extra.surcharge(), extra.maximumQuantity())));
                    return new Product(product.id(), product.name(), product.price(),
                            product.active(), product.available(), extras, product.allergens());
                })
                .toList();
    }
}
