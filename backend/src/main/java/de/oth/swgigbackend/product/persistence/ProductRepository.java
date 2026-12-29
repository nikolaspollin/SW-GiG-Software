package de.oth.swgigbackend.product.persistence;

import de.oth.swgigbackend.menu.domain.LifecycleStatus;
import de.oth.swgigbackend.product.domain.Product;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.util.Collection;
import java.util.List;
import java.util.UUID;

public interface ProductRepository extends JpaRepository<Product, UUID> {
    // Load the categories used by ProductResponse together with the page's products.
    @EntityGraph(attributePaths = "category")
    @Query("""
            select p from Product p
            where lower(p.name) like lower(:namePattern) escape '!'
                and (:lifecycleStatus is null or p.lifecycleStatus = :lifecycleStatus)
                and (:available is null or p.available = :available)
            """)
    Page<Product> search(String namePattern, LifecycleStatus lifecycleStatus, Boolean available, Pageable pageable);

    boolean existsByAllergensId(UUID allergenId);

    @Query("select p from Product p join fetch p.category")
    List<Product> findAllWithCategory();

    List<Product> findAllByCategoryId(UUID categoryId);

    List<Product> findAllByCategoryIdInAndLifecycleStatusOrderByNameAscIdAsc(
            Collection<UUID> categoryIds, LifecycleStatus lifecycleStatus);
}
