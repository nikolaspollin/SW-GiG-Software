package de.oth.swgigbackend.feedback.api;

import de.oth.swgigbackend.feedback.domain.Feedback;
import de.oth.swgigbackend.feedback.domain.FeedbackFollowUp;
import de.oth.swgigbackend.feedback.domain.FeedbackFollowUp.Status;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/** Request and response records for the staff feedback endpoints (US36). */
public final class FeedbackStaffDtos {
    private FeedbackStaffDtos() {
    }

    public record FollowUpCreateInput(@NotNull UUID assigneeId,
                                      @NotBlank @Size(max = 500) String note,
                                      @NotNull Status status,
                                      @NotNull LocalDate dueDate) {}

    // version is the one the editor saw. Edits of an outdated version are rejected.
    public record FollowUpEditInput(@NotNull Long version,
                                    @NotNull UUID assigneeId,
                                    @NotBlank @Size(max = 500) String note,
                                    @NotNull Status status,
                                    @NotNull LocalDate dueDate) {}

    public record FollowUpView(UUID id, long version, UUID feedbackId, String tableName, int rating,
                               String feedbackText, UUID assigneeId, String assigneeName, Status status,
                               String note, LocalDate dueDate, String createdBy, Instant createdAt,
                               Instant updatedAt) {
        public static FollowUpView from(FeedbackFollowUp followUp) {
            var feedback = followUp.getFeedback();
            return new FollowUpView(followUp.getId(), followUp.getVersion(), feedback.getId(), feedback.getTableName(),
                    feedback.getRating(), feedback.getText(), followUp.getAssignee().getId(),
                    followUp.getAssignee().getName(), followUp.getStatus(), followUp.getNote(), followUp.getDueDate(),
                    followUp.getCreatedBy(), followUp.getCreatedAt(), followUp.getUpdatedAt());
        }
    }

    public record ManagedFeedbackView(UUID id, String tableName, int rating, String text, Instant createdAt,
                                      Instant updatedAt, List<FollowUpView> followUps) {
        public static ManagedFeedbackView from(Feedback feedback, List<FollowUpView> followUps) {
            return new ManagedFeedbackView(feedback.getId(), feedback.getTableName(), feedback.getRating(),
                    feedback.getText(), feedback.getCreatedAt(), feedback.getUpdatedAt(), followUps);
        }
    }

    public record AssigneeView(UUID id, String name) {}
}
