package de.oth.swgigbackend.order;

import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.List;

/**
 * Read-only totals over submitted orders and their amendments, used by the reports (US33).
 * Orders and amendments stay internal to this package; the reports only see these records.
 */
@Component
public class OrderReportQueries {
    private final OrderRepository orders;
    private final AmendmentRepository amendments;

    public OrderReportQueries(OrderRepository orders, AmendmentRepository amendments) {
        this.orders = orders;
        this.amendments = amendments;
    }

    public record SourceTotal(OrderSource source, long count) {}

    public record SubmissionTime(Instant cartStartedAt, Instant submittedAt) {}

    public record ExtraTotal(String name, long quantity, long orders) {}

    public record AmendmentTotal(String status, long count) {}

    public List<SourceTotal> countBySource(Instant fromTime, Instant untilTime, String tableName,
                                           OrderSource source) {
        return orders.countBySource(fromTime, untilTime, tableName, source).stream()
                .map(row -> new SourceTotal((OrderSource) row[0], ((Number) row[1]).longValue()))
                .toList();
    }

    public List<SubmissionTime> submissionTimes(Instant fromTime, Instant untilTime, String tableName,
                                                OrderSource source) {
        return orders.submissionTimes(fromTime, untilTime, tableName, source).stream()
                .map(row -> new SubmissionTime((Instant) row[0], (Instant) row[1]))
                .toList();
    }

    public List<ExtraTotal> extraTotals(Instant fromTime, Instant untilTime, String tableName,
                                        OrderSource source) {
        return orders.extraTotals(fromTime, untilTime, tableName, source).stream()
                .map(row -> new ExtraTotal((String) row[0], ((Number) row[1]).longValue(),
                        ((Number) row[2]).longValue()))
                .toList();
    }

    public List<AmendmentTotal> amendmentTotals(Instant fromTime, Instant untilTime, String tableName,
                                                OrderSource source) {
        return amendments.countByStatus(fromTime, untilTime, tableName, source).stream()
                .map(row -> new AmendmentTotal(row[0].toString(), ((Number) row[1]).longValue()))
                .toList();
    }
}
