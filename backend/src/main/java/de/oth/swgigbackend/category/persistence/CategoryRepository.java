package de.oth.swgigbackend.category.persistence;

import de.oth.swgigbackend.category.domain.Category;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface CategoryRepository extends JpaRepository<Category, UUID> {
    boolean existsByInternalName(String internalName);

    // Updates may keep their own name, but may not take another category's name.
    // Updating category itself must not be considered for duplicate internal names
    boolean existsByInternalNameAndIdNot(String internalName, UUID id);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select c from Category c where c.id = :categoryId")
    Optional<Category> findByIdForUpdate(@Param("categoryId") UUID categoryId);

    // Keep the categories available until their new assignments are committed.
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select c from Category c where c.id in :ids order by c.id")
    List<Category> findAllByIdForUpdate(@Param("ids") Collection<UUID> ids);
}
