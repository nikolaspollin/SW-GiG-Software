package de.oth.swgigbackend.preparation.persistence;

import de.oth.swgigbackend.preparation.domain.RoutingRule;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.util.List;
import java.util.UUID;

public interface RoutingRuleRepository extends JpaRepository<RoutingRule, UUID> {
    List<RoutingRule> findAllByStationIdOrderByTargetTypeAscTargetIdAsc(UUID stationId);

    @Query("""
            select r from RoutingRule r join fetch r.station
            where r.active = true and (
                (r.targetType = PRODUCT and r.targetId = :productId) or
                (r.targetType = CATEGORY and r.targetId = :categoryId and exists (
                    select 1 from Category c where c.id = r.targetId and c.lifecycleStatus <> ARCHIVED)))
            order by case when r.targetType = PRODUCT then 0 else 1 end
            """)
    List<RoutingRule> findMatchingRules(UUID productId, UUID categoryId);
}
