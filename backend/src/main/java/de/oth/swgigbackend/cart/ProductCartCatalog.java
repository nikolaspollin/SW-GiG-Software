package de.oth.swgigbackend.cart;

import de.oth.swgigbackend.product.application.ProductService;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Map;

/** Adapts the product catalog for the cart. Extras follow with US13. */
@Component
class ProductCartCatalog implements CartCatalog {
    private final ProductService productService;

    ProductCartCatalog(ProductService productService) {
        this.productService = productService;
    }

    @Override
    public List<Product> products() {
        return productService.getCatalogProducts().stream()
                .map(product -> new Product(product.id(), product.name(), product.price(),
                        product.active(), product.available(), Map.of(), product.allergens()))
                .toList();
    }
}
