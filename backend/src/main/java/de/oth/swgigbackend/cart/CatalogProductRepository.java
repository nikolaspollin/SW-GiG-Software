package de.oth.swgigbackend.cart;

import de.oth.swgigbackend.product.domain.Product;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;

import java.util.List;
import java.util.UUID;

interface CatalogProductRepository extends Repository<Product, UUID> {
    // The cart needs every product, also inactive ones, to explain why an item can no longer be ordered.
    @Query("select p from Product p join fetch p.category")
    List<Product> findAllWithCategory();
}
