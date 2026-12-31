package de.oth.swgigbackend.allergen.persistence;

import de.oth.swgigbackend.allergen.domain.Allergen;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface AllergenRepository extends JpaRepository<Allergen, UUID> {
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select a from Allergen a where a.id = :id")
    Optional<Allergen> findByIdForUpdate(@Param("id") UUID id);

    // Product writes take the same lock as deletion until their assignments are saved.
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select a from Allergen a where a.id in :ids order by a.id")
    List<Allergen> findAllByIdForUpdate(@Param("ids") Collection<UUID> ids);
}
