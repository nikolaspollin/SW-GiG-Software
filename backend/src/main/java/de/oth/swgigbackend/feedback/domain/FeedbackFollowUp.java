package de.oth.swgigbackend.feedback.domain;

import de.oth.swgigbackend.staff.domain.Staff;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import jakarta.persistence.Version;

import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

/** A follow-up action for a guest feedback entry, assigned by a manager to a service staff member (US36). */
@Entity
@Table(name = "feedback_follow_ups", indexes = {
        @Index(name = "idx_follow_up_feedback", columnList = "feedback_id"),
        @Index(name = "idx_follow_up_assignee", columnList = "assignee_id")
})
public class FeedbackFollowUp {
    public enum Status { OPEN, IN_PROGRESS, DONE, CANCELLED }

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "feedback_id", nullable = false)
    private Feedback feedback;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "assignee_id", nullable = false)
    private Staff assignee;

    @Column(nullable = false, length = 500)
    private String note;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private Status status;

    @Column(name = "due_date", nullable = false)
    private LocalDate dueDate;

    @Column(name = "created_by", nullable = false, length = 120)
    private String createdBy;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    @Version
    private long version;

    protected FeedbackFollowUp() {
    }

    public FeedbackFollowUp(Feedback feedback, Staff assignee, String note, Status status, LocalDate dueDate,
                            String createdBy) {
        this.feedback = feedback;
        this.assignee = assignee;
        this.note = note;
        this.status = status;
        this.dueDate = dueDate;
        this.createdBy = createdBy;
        this.createdAt = Instant.now();
        this.updatedAt = createdAt;
    }

    public void edit(Staff assignee, String note, Status status, LocalDate dueDate) {
        this.assignee = assignee;
        this.note = note;
        this.status = status;
        this.dueDate = dueDate;
        this.updatedAt = Instant.now();
    }

    // Cancelled actions stay in the database so the feedback keeps its history.
    public void cancel() {
        this.status = Status.CANCELLED;
        this.updatedAt = Instant.now();
    }

    public UUID getId() { return id; }
    public Feedback getFeedback() { return feedback; }
    public Staff getAssignee() { return assignee; }
    public String getNote() { return note; }
    public Status getStatus() { return status; }
    public LocalDate getDueDate() { return dueDate; }
    public String getCreatedBy() { return createdBy; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getUpdatedAt() { return updatedAt; }
    public long getVersion() { return version; }
}
