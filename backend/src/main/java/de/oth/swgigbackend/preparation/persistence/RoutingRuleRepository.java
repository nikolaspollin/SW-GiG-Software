package de.oth.swgigbackend.preparation.persistence;

import de.oth.swgigbackend.preparation.api.RoutingRuleResponse.ProductOption;
import de.oth.swgigbackend.preparation.domain.RoutingRule;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.util.List;
import java.util.UUID;

public interface RoutingRuleRepository extends JpaRepository<RoutingRule, UUID> {
    List<RoutingRule> findAllByStationIdOrderByTargetTypeAscTargetIdAsc(UUID stationId);

    @Query("""
            select p.id, concat(p.name, ' (', c.displayName, ')'),
                   p.lifecycleStatus = ARCHIVED or c.lifecycleStatus = ARCHIVED
            from Product p join p.category c
            order by lower(p.name), lower(c.displayName), p.id
            """)
    List<ProductOption> findProductOptions();

    @Query("""
            select r.station.id from RoutingRule r
            join Product p on p.id = :productId
            where r.active = true and p.lifecycleStatus <> ARCHIVED and p.category.lifecycleStatus <> ARCHIVED
                and ((r.targetType = PRODUCT and r.targetId = p.id) or
                     (r.targetType = CATEGORY and r.targetId = p.category.id))
            order by case when r.targetType = PRODUCT then 0 else 1 end
            """)
    List<UUID> findMatchingStationIds(UUID productId);
}
