package de.oth.swgigbackend.order;

import de.oth.swgigbackend.order.OrderClarification.Status;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.UUID;

interface ClarificationRepository extends JpaRepository<OrderClarification, UUID> {
    @EntityGraph(attributePaths = "order")
    @Query("""
            select c from OrderClarification c
            where c.status in :statuses
              and locate(lower(:tableName), lower(c.order.tableName)) > 0
              and (:fromTime is null or c.createdAt >= :fromTime)
              and (:untilTime is null or c.createdAt < :untilTime)
            """)
    Page<OrderClarification> search(Collection<Status> statuses, String tableName, Instant fromTime,
                                    Instant untilTime, Pageable pageable);

    @EntityGraph(attributePaths = "order")
    @Query("select c from OrderClarification c where c.order.id in :orderIds order by c.createdAt")
    List<OrderClarification> findByOrderIds(Collection<UUID> orderIds);
}
