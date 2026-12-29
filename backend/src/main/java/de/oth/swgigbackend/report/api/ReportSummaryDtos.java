package de.oth.swgigbackend.report.api;

import de.oth.swgigbackend.report.api.ReportDtos.FilterView;
import de.oth.swgigbackend.report.api.ReportDtos.ReportMetrics;
import de.oth.swgigbackend.report.domain.ReportAiSummary;
import de.oth.swgigbackend.report.domain.SummaryStatus;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

public final class ReportSummaryDtos {
    private ReportSummaryDtos() {
    }

    // version is the one the manager saw. Stale edits and approvals are rejected.
    public record EditInput(@NotNull Long version, @NotBlank @Size(max = ReportAiSummary.MAX_TEXT_LENGTH) String text) {}

    public record ApproveInput(@NotNull Long version) {}

    public record SnapshotView(UUID id, long reportVersion, LocalDate fromDate, LocalDate untilDate,
                               List<FilterView> filters, ReportMetrics metrics, Instant createdAt) {}

    public record SummaryView(UUID id, long version, UUID reportId, String reportName, SummaryStatus status,
                              String promptVersion, String text, SnapshotView snapshot, Instant createdAt,
                              Instant updatedAt, Instant approvedAt) {}
}
