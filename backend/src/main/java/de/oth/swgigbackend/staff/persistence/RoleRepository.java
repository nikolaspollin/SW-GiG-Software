package de.oth.swgigbackend.staff.persistence;

import de.oth.swgigbackend.staff.domain.Role;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;
import java.util.UUID;

public interface RoleRepository extends JpaRepository<Role, UUID> {
    Optional<Role> findByName(Role.Name name);
}
