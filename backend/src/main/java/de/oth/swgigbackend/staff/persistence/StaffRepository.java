package de.oth.swgigbackend.staff.persistence;

import de.oth.swgigbackend.staff.domain.Role;
import de.oth.swgigbackend.staff.domain.Staff;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Stores staff members and searches them by name, role and active flag. */
public interface StaffRepository extends JpaRepository<Staff, UUID> {
    Optional<Staff> findByEmail(String email);

    boolean existsByEmail(String email);

    boolean existsByEmailAndIdNot(String email, UUID id);

    @Query("select s.email from Staff s where s.active = true and s.procurementContact = true")
    List<String> findActiveProcurementEmails();

    // Invited people without a password do not count, because they cannot sign in yet.
    @Query("""
            select count(s) from Staff s join s.roles r
            where s.active = true and r.name = :role and s.id <> :staffId
                and not exists (select 1 from StaffInvitation i where i.staff = s and i.acceptedAt is null)
            """)
    long countOthersAbleToSignInWithRole(Role.Name role, UUID staffId);

    @Query("""
            select s from Staff s
            where lower(s.name) like lower(:namePattern) escape '!'
                and (:active is null or s.active = :active)
                and (:role is null or exists (
                    select 1 from Staff x join x.roles r where x = s and r.name = :role))
            """)
    Page<Staff> search(String namePattern, Role.Name role, Boolean active, Pageable pageable);

    @Query("""
            select s from Staff s
            where s.active = true and exists (
                select 1 from Staff x join x.roles r where x = s and r.name = :role)
            order by lower(s.name), s.id
            """)
    List<Staff> findActiveWithRole(Role.Name role);
}
