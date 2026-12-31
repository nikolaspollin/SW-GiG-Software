package de.oth.swgigbackend.product.persistence;

import de.oth.swgigbackend.menu.domain.LifecycleStatus;
import de.oth.swgigbackend.product.domain.Product;
import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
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

    // Serialize updates to the product and its owned extras.
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select p from Product p where p.id = :productId")
    Optional<Product> findByIdForUpdate(UUID productId);

    @Query("select p from Product p join fetch p.category")
    List<Product> findAllWithCategory();

    List<Product> findAllByCategoryId(UUID categoryId);

    List<Product> findAllByCategoryIdInAndLifecycleStatusOrderByNameAscIdAsc(
            Collection<UUID> categoryIds, LifecycleStatus lifecycleStatus);

    // Exclude the whole product as soon as one of its allergens matches the filter.
    @Query("""
            select p from Product p
            where p.category.id in :categoryIds
                and p.lifecycleStatus = :lifecycleStatus
                and not exists (
                    select 1 from Product matchedProduct join matchedProduct.allergens allergen
                    where matchedProduct.id = p.id and allergen.id in :excludedAllergenIds
                )
            order by p.name, p.id
            """)
    List<Product> findProductsExcludingAllergens(Collection<UUID> categoryIds, LifecycleStatus lifecycleStatus,
                                                 Collection<UUID> excludedAllergenIds);
}
