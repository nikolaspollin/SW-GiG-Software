package de.oth.swgigbackend.staff.persistence;

import de.oth.swgigbackend.staff.domain.StaffInvitation;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Stores the invitations of staff members and finds them by the hash of their link. */
public interface StaffInvitationRepository extends JpaRepository<StaffInvitation, UUID> {
    Optional<StaffInvitation> findByTokenHash(String tokenHash);

    // The lock makes two requests with the same link wait for one another, so only the first one succeeds.
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select i from StaffInvitation i where i.tokenHash = :tokenHash")
    Optional<StaffInvitation> findByTokenHashForUpdate(String tokenHash);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select i from StaffInvitation i where i.staff.id = :staffId")
    Optional<StaffInvitation> findByStaffIdForUpdate(UUID staffId);

    @Query("select i from StaffInvitation i where i.acceptedAt is null and i.staff.id in :staffIds")
    List<StaffInvitation> findOpenByStaffIds(Collection<UUID> staffIds);
}
