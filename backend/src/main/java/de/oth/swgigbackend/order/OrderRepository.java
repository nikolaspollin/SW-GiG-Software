package de.oth.swgigbackend.order;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

interface OrderRepository extends JpaRepository<CustomerOrder, UUID> {
    Optional<CustomerOrder> findBySessionIdAndSubmissionKey(UUID sessionId, UUID submissionKey);

    List<CustomerOrder> findBySessionIdOrderBySubmittedAtDesc(UUID sessionId);

    // Tables only see their own orders.
    Optional<CustomerOrder> findByIdAndSessionId(UUID id, UUID sessionId);

    // Report totals (US33). An empty table name and a null source mean "no filter".
    @Query("""
            select o.source, count(o) from CustomerOrder o
            where o.submittedAt >= :fromTime and o.submittedAt < :untilTime
              and (:tableName = '' or locate(lower(:tableName), lower(o.tableName)) > 0)
              and (:source is null or o.source = :source)
            group by o.source
            """)
    List<Object[]> countBySource(Instant fromTime, Instant untilTime, String tableName, OrderSource source);

    @Query("""
            select o.cartStartedAt, o.submittedAt from CustomerOrder o
            where o.submittedAt >= :fromTime and o.submittedAt < :untilTime
              and o.cartStartedAt is not null
              and (:tableName = '' or locate(lower(:tableName), lower(o.tableName)) > 0)
              and (:source is null or o.source = :source)
            """)
    List<Object[]> submissionTimes(Instant fromTime, Instant untilTime, String tableName, OrderSource source);

    // Extra quantities are per serving, so they are multiplied by the ordered servings.
    @Query("""
            select e.name, sum(e.quantity * i.quantity), count(distinct o.id)
            from CustomerOrder o join o.items i join i.extras e
            where o.submittedAt >= :fromTime and o.submittedAt < :untilTime
              and (:tableName = '' or locate(lower(:tableName), lower(o.tableName)) > 0)
              and (:source is null or o.source = :source)
            group by e.name
            order by sum(e.quantity * i.quantity) desc, e.name asc
            """)
    List<Object[]> extraTotals(Instant fromTime, Instant untilTime, String tableName, OrderSource source);
}
