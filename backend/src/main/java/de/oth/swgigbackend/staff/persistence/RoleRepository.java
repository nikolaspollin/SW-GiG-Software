package de.oth.swgigbackend.staff.persistence;

import de.oth.swgigbackend.staff.domain.Role;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Loads the fixed staff roles. */
public interface RoleRepository extends JpaRepository<Role, UUID> {
    Optional<Role> findByName(Role.Name name);

    List<Role> findAllByNameIn(Collection<Role.Name> names);

    // Serializes all changes that could remove the last active manager.
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select r from Role r where r.name = :name")
    Optional<Role> findByNameForUpdate(Role.Name name);
}
