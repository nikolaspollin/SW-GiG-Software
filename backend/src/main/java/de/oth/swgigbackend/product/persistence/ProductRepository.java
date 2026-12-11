package de.oth.swgigbackend.product.persistence;

import de.oth.swgigbackend.product.domain.Product;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

public interface ProductRepository extends JpaRepository<Product, UUID> {
    @Override
    // Categories are loaded with products
    @EntityGraph(attributePaths = "category")
    List<Product> findAll();

    List<Product> findAllByCategoryId(UUID categoryId);
}
