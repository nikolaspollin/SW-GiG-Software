package de.oth.swgigbackend.report.domain;

import de.oth.swgigbackend.staff.domain.Staff;
import jakarta.persistence.CollectionTable;
import jakarta.persistence.Column;
import jakarta.persistence.ElementCollection;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.OrderColumn;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import org.hibernate.annotations.BatchSize;

import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Saved report criteria (US33). The KPIs are calculated from the stored orders and amendments
 * whenever the report is opened, so a report never shows outdated numbers.
 */
@Entity
@Table(name = "saved_reports")
public class SavedReport {
    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(nullable = false, length = 120)
    private String name;

    @Column(name = "from_date", nullable = false)
    private LocalDate fromDate;

    @Column(name = "until_date", nullable = false)
    private LocalDate untilDate;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "owner_id", nullable = false)
    private Staff owner;

    @ElementCollection
    @BatchSize(size = 50)
    @CollectionTable(name = "saved_report_filters", joinColumns = @JoinColumn(name = "report_id"))
    @OrderColumn(name = "filter_position")
    private List<ReportFilter> filters = new ArrayList<>();

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    @Version
    private long version;

    protected SavedReport() {
    }

    public SavedReport(String name, LocalDate fromDate, LocalDate untilDate, Staff owner, List<ReportFilter> filters) {
        this.name = name;
        this.fromDate = fromDate;
        this.untilDate = untilDate;
        this.owner = owner;
        replaceFilters(filters);
        this.createdAt = Instant.now();
        this.updatedAt = createdAt;
    }

    public void edit(String name, LocalDate fromDate, LocalDate untilDate, List<ReportFilter> filters) {
        this.name = name;
        this.fromDate = fromDate;
        this.untilDate = untilDate;
        replaceFilters(filters);
        this.updatedAt = Instant.now();
    }

    private void replaceFilters(List<ReportFilter> filters) {
        this.filters.clear();
        this.filters.addAll(filters);
    }

    public UUID getId() { return id; }
    public String getName() { return name; }
    public LocalDate getFromDate() { return fromDate; }
    public LocalDate getUntilDate() { return untilDate; }
    public Staff getOwner() { return owner; }
    public List<ReportFilter> getFilters() { return List.copyOf(filters); }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getUpdatedAt() { return updatedAt; }
    public long getVersion() { return version; }
}
