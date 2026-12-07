package de.oth.swgigbackend.preparation.persistence;

import de.oth.swgigbackend.preparation.domain.PreparationStation;
import de.oth.swgigbackend.preparation.domain.PreparationStation.Type;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.util.UUID;

public interface PreparationStationRepository extends JpaRepository<PreparationStation, UUID> {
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
