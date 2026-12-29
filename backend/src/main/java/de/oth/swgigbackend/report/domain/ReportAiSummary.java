package de.oth.swgigbackend.report.domain;

import de.oth.swgigbackend.staff.domain.Staff;
import jakarta.persistence.CascadeType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.OneToOne;
import jakarta.persistence.Table;
import jakarta.persistence.Version;

import java.time.Instant;
import java.util.UUID;

/** An editable AI draft that belongs to a saved report and one frozen snapshot (US39). */
@Entity
@Table(name = "report_ai_summaries")
public class ReportAiSummary {
    public static final int MAX_TEXT_LENGTH = 4000;

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "report_id", nullable = false)
    private SavedReport report;

    @OneToOne(fetch = FetchType.LAZY, optional = false, cascade = CascadeType.ALL, orphanRemoval = true)
    @JoinColumn(name = "snapshot_id", nullable = false, unique = true)
    private ReportSnapshot snapshot;

    @Column(name = "prompt_version", nullable = false, length = 40)
    private String promptVersion;

    @Column(nullable = false, length = MAX_TEXT_LENGTH)
    private String text;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private SummaryStatus status;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "created_by")
    private Staff createdBy;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "approved_by")
    private Staff approvedBy;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    @Column(name = "approved_at")
    private Instant approvedAt;

    @Version
    private long version;

    protected ReportAiSummary() {
    }

    public ReportAiSummary(SavedReport report, ReportSnapshot snapshot, String promptVersion, String text,
                           Staff createdBy) {
        this.report = report;
        this.snapshot = snapshot;
        this.promptVersion = promptVersion;
        this.text = text;
        this.createdBy = createdBy;
        this.status = SummaryStatus.DRAFT;
        this.createdAt = Instant.now();
        this.updatedAt = createdAt;
    }

    public void editText(String text) {
        this.text = text;
        this.updatedAt = Instant.now();
    }

    public void approve(Staff manager) {
        this.status = SummaryStatus.APPROVED;
        this.approvedBy = manager;
        this.approvedAt = Instant.now();
        this.updatedAt = approvedAt;
    }

    public UUID getId() { return id; }
    public SavedReport getReport() { return report; }
    public ReportSnapshot getSnapshot() { return snapshot; }
    public String getPromptVersion() { return promptVersion; }
    public String getText() { return text; }
    public SummaryStatus getStatus() { return status; }
    public Staff getCreatedBy() { return createdBy; }
    public Staff getApprovedBy() { return approvedBy; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getUpdatedAt() { return updatedAt; }
    public Instant getApprovedAt() { return approvedAt; }
    public long getVersion() { return version; }
}
