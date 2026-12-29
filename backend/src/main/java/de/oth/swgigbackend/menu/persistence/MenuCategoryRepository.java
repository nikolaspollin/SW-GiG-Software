package de.oth.swgigbackend.menu.persistence;

import de.oth.swgigbackend.menu.domain.Menu;
import de.oth.swgigbackend.menu.domain.MenuCategory;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface MenuCategoryRepository extends JpaRepository<MenuCategory, UUID> {
    // DTO Mapper needs Category attributes anyways, therefore lazy loading is overridden here via EntityGraph annotation
    @EntityGraph(attributePaths = "category")
    List<MenuCategory> findAllByMenuIdOrderByDisplayOrder(UUID menuId);

    @EntityGraph(attributePaths = "category")
    @Query("""
            select link from MenuCategory link
            where link.menu.id = :menuId
                and link.category.id = (select p.category.id from Product p where p.id = :productId)
            """)
    Optional<MenuCategory> findByMenuIdAndProductId(@Param("menuId") UUID menuId, @Param("productId") UUID productId);

    // Finds MenuCategory by its id and additionally checks menu assignment
    Optional<MenuCategory> findByMenuIdAndId(UUID menuId, UUID id);

    boolean existsByMenuIdAndDisplayOrderAndIdNot(UUID menuId, int displayOrder, UUID id);

    // Without the explicit query, method would only return MenuCategory entities
    @Query("select m from MenuCategory link join link.menu m where link.category.id = :categoryId order by m.name, m.id")
    List<Menu> findMenusByCategoryId(@Param("categoryId") UUID categoryId);
}
