package de.oth.swgigbackend.report.api;

import de.oth.swgigbackend.report.domain.ReportFilter;
import de.oth.swgigbackend.report.domain.SavedReport;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

public final class ReportDtos {
    private ReportDtos() {
    }

    // filters: up to 10 criteria, e.g. {"field":"TABLE","value":"Tisch 1"} or {"field":"SOURCE","value":"QR"}.
    public record FilterInput(@NotNull ReportFilter.Field field,
                              @NotBlank @Size(max = 120) String value) {}

    public record CreateInput(@NotBlank @Size(max = 120) String name,
                              @NotNull LocalDate fromDate,
                              @NotNull LocalDate untilDate,
                              @Size(max = 10) List<@NotNull @Valid FilterInput> filters) {}

    // version is the one the editor saw. Edits of an outdated version are rejected.
    public record EditInput(@NotNull Long version,
                            @NotBlank @Size(max = 120) String name,
                            @NotNull LocalDate fromDate,
                            @NotNull LocalDate untilDate,
                            @Size(max = 10) List<@NotNull @Valid FilterInput> filters) {}

    // The address only receives this one email and is not stored with the report.
    public record SendInput(@NotBlank @Email @Size(min = 3, max = 254) String recipient, @NotNull Long version) {}

    public record FilterView(ReportFilter.Field field, String value) {
        static FilterView from(ReportFilter filter) {
            return new FilterView(filter.field(), filter.value());
        }
    }

    public record ReportSummary(UUID id, long version, String name, LocalDate fromDate, LocalDate untilDate,
                                List<FilterView> filters, String ownerName, Instant createdAt, Instant updatedAt) {
        public static ReportSummary from(SavedReport report) {
            return new ReportSummary(report.getId(), report.getVersion(), report.getName(), report.getFromDate(),
                    report.getUntilDate(), report.getFilters().stream().map(FilterView::from).toList(),
                    report.getOwner().getName(), report.getCreatedAt(), report.getUpdatedAt());
        }
    }

    public record ExtraMetric(String name, long quantity, long orders) {}

    public record AmendmentStatusMetric(String status, long count) {}

    // qrShare is between 0 and 1. It and the average time are null when the period has no data for them.
    public record ReportMetrics(long orderCount, long qrOrders, long serviceOrders, Double qrShare,
                                long timedOrderCount, Double averageDraftToSubmissionSeconds,
                                List<ExtraMetric> commonExtras, long amendmentCount,
                                List<AmendmentStatusMetric> amendmentsByStatus) {}

    public record ReportDetail(ReportSummary report, ReportMetrics metrics) {}
}
