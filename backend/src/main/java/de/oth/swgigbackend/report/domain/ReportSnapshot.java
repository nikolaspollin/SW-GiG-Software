package de.oth.swgigbackend.report.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.Lob;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;

import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

/**
 * Frozen values of a report when an AI summary was created (US39). Later edits of the report
 * do not change an existing snapshot.
 */
@Entity
@Table(name = "report_snapshots")
public class ReportSnapshot {
    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "report_id", nullable = false)
    private SavedReport report;

    @Column(name = "report_version", nullable = false)
    private long reportVersion;

    @Column(name = "from_date", nullable = false)
    private LocalDate fromDate;

    @Column(name = "until_date", nullable = false)
    private LocalDate untilDate;

    @Lob
    @Column(name = "filters_json", nullable = false)
    private String filtersJson;

    @Lob
    @Column(name = "metrics_json", nullable = false)
    private String metricsJson;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    protected ReportSnapshot() {
    }

    public ReportSnapshot(SavedReport report, long reportVersion, LocalDate fromDate, LocalDate untilDate,
                          String filtersJson, String metricsJson) {
        this.report = report;
        this.reportVersion = reportVersion;
        this.fromDate = fromDate;
        this.untilDate = untilDate;
        this.filtersJson = filtersJson;
        this.metricsJson = metricsJson;
        this.createdAt = Instant.now();
    }

    public UUID getId() { return id; }
    public SavedReport getReport() { return report; }
    public long getReportVersion() { return reportVersion; }
    public LocalDate getFromDate() { return fromDate; }
    public LocalDate getUntilDate() { return untilDate; }
    public String getFiltersJson() { return filtersJson; }
    public String getMetricsJson() { return metricsJson; }
    public Instant getCreatedAt() { return createdAt; }
}
