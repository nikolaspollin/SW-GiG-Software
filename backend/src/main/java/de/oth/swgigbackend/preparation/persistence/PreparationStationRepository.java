package de.oth.swgigbackend.preparation.persistence;

import de.oth.swgigbackend.preparation.domain.PreparationStation;
import de.oth.swgigbackend.preparation.domain.PreparationStation.Type;
import de.oth.swgigbackend.staff.domain.Role;
import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;

import java.util.Collection;
import java.util.List;
import java.util.Set;
import java.util.UUID;

public interface PreparationStationRepository extends JpaRepository<PreparationStation, UUID> {
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select s from PreparationStation s where s.id in :ids order by s.id")
    List<PreparationStation> findAllByIdForUpdate(Collection<UUID> ids);

    @Query("""
            select count(m) > 0 from PreparationStation s join s.staff m join m.roles r
            where s.id = :stationId and m.id = :staffId and m.active = true and r.name = :role
            """)
    boolean hasAssignedStaff(UUID stationId, UUID staffId, Role.Name role);

    @Query("select s.id from PreparationStation s join s.staff m where m.id = :staffId")
    Set<UUID> assignedStationIds(UUID staffId);

    @Query("""
            select s from PreparationStation s
            where lower(s.name) like lower(:namePattern) escape '!'
                and (:type is null or s.type = :type)
                and (:active is null or s.active = :active)
                and (:targetId is null or exists (
                    select 1 from RoutingRule r where r.station = s and r.targetId = :targetId))
            """)
    Page<PreparationStation> search(String namePattern, Type type, Boolean active, UUID targetId, Pageable pageable);
}
