package de.oth.swgigbackend.report.application;

import de.oth.swgigbackend.order.OrderReportQueries;
import de.oth.swgigbackend.order.OrderReportQueries.AmendmentTotal;
import de.oth.swgigbackend.order.OrderSource;
import de.oth.swgigbackend.report.api.ReportDtos.AmendmentStatusMetric;
import de.oth.swgigbackend.report.api.ReportDtos.ExtraMetric;
import de.oth.swgigbackend.report.api.ReportDtos.ReportMetrics;
import de.oth.swgigbackend.report.domain.ReportFilter;
import de.oth.swgigbackend.report.domain.SavedReport;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.util.Comparator;
import java.util.List;

/** Calculates the KPI values of a saved report from the stored orders and amendments (US33). */
@Service
public class ReportMetricsService {
    // Report days are whole days in the restaurant's time zone: from inclusive, until inclusive.
    private static final ZoneId REPORT_ZONE = ZoneId.of("Europe/Berlin");
    private static final int COMMON_EXTRA_LIMIT = 5;
    private static final List<String> AMENDMENT_STATUS_ORDER =
            List.of("PENDING", "APPLIED", "REJECTED", "CANCELLED");

    private final OrderReportQueries queries;

    public ReportMetricsService(OrderReportQueries queries) {
        this.queries = queries;
    }

    public ReportMetrics calculate(SavedReport report) {
        Instant fromTime = report.getFromDate().atStartOfDay(REPORT_ZONE).toInstant();
        Instant untilTime = report.getUntilDate().plusDays(1).atStartOfDay(REPORT_ZONE).toInstant();
        String tableName = tableFilter(report.getFilters());
        OrderSource source = sourceFilter(report.getFilters());

        long qrOrders = 0;
        long serviceOrders = 0;
        for (var total : queries.countBySource(fromTime, untilTime, tableName, source)) {
            if (total.source() == OrderSource.QR) {
                qrOrders = total.count();
            } else {
                serviceOrders = total.count();
            }
        }
        long orderCount = qrOrders + serviceOrders;
        Double qrShare = orderCount == 0 ? null : (double) qrOrders / orderCount;

        // Orders without the cart start snapshot stay out of the average instead of counting as zero.
        var submissionTimes = queries.submissionTimes(fromTime, untilTime, tableName, source);
        Double averageSeconds = submissionTimes.isEmpty() ? null : submissionTimes.stream()
                .mapToDouble(time -> Duration.between(time.cartStartedAt(), time.submittedAt()).toMillis() / 1000.0)
                .average()
                .orElseThrow();

        var commonExtras = queries.extraTotals(fromTime, untilTime, tableName, source).stream()
                .limit(COMMON_EXTRA_LIMIT)
                .map(extra -> new ExtraMetric(extra.name(), extra.quantity(), extra.orders()))
                .toList();

        var amendmentTotals = queries.amendmentTotals(fromTime, untilTime, tableName, source);
        long amendmentCount = amendmentTotals.stream().mapToLong(AmendmentTotal::count).sum();
        var amendmentsByStatus = amendmentTotals.stream()
                .sorted(Comparator.comparingInt(total -> AMENDMENT_STATUS_ORDER.indexOf(total.status())))
                .map(total -> new AmendmentStatusMetric(total.status(), total.count()))
                .toList();

        return new ReportMetrics(orderCount, qrOrders, serviceOrders, qrShare, submissionTimes.size(),
                averageSeconds, commonExtras, amendmentCount, amendmentsByStatus);
    }

    private static String tableFilter(List<ReportFilter> filters) {
        return filters.stream()
                .filter(filter -> filter.field() == ReportFilter.Field.TABLE)
                .map(ReportFilter::value)
                .findFirst()
                .orElse("");
    }

    private static OrderSource sourceFilter(List<ReportFilter> filters) {
        return filters.stream()
                .filter(filter -> filter.field() == ReportFilter.Field.SOURCE)
                .map(filter -> OrderSource.valueOf(filter.value()))
                .findFirst()
                .orElse(null);
    }
}
