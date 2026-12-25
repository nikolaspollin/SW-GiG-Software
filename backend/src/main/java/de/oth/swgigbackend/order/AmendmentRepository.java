package de.oth.swgigbackend.order;

import de.oth.swgigbackend.order.OrderAmendment.Status;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

interface AmendmentRepository extends JpaRepository<OrderAmendment, UUID> {
    @EntityGraph(attributePaths = "order")
    @Query("""
            select a from OrderAmendment a
            where a.status in :statuses
              and locate(lower(:tableName), lower(a.order.tableName)) > 0
              and (:fromTime is null or a.createdAt >= :fromTime)
              and (:untilTime is null or a.createdAt < :untilTime)
            """)
    Page<OrderAmendment> search(Collection<Status> statuses, String tableName, Instant fromTime, Instant untilTime,
                                Pageable pageable);

    // Oldest change first. Applied amendments never change again, so this is the order they were applied in.
    @EntityGraph(attributePaths = "order")
    @Query("select a from OrderAmendment a where a.order.id in :orderIds order by a.updatedAt")
    List<OrderAmendment> findByOrderIds(Collection<UUID> orderIds);

    @Query("select a.order.id from OrderAmendment a where a.id = :id")
    Optional<UUID> findOrderId(UUID id);

    @Query("""
            select a.status, count(a) from OrderAmendment a
            where a.createdAt >= :fromTime and a.createdAt < :untilTime
              and (:tableName = '' or locate(lower(:tableName), lower(a.order.tableName)) > 0)
              and (:source is null or a.order.source = :source)
            group by a.status
            order by a.status
            """)
    List<Object[]> countByStatus(Instant fromTime, Instant untilTime, String tableName, OrderSource source);
}
