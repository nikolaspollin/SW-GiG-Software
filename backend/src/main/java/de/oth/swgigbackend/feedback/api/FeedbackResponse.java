package de.oth.swgigbackend.feedback.api;

import de.oth.swgigbackend.feedback.domain.Feedback;

import java.time.Instant;
import java.util.UUID;

public record FeedbackResponse(UUID id, int rating, String text, Instant createdAt, Instant updatedAt) {
    public static FeedbackResponse from(Feedback feedback) {
        return new FeedbackResponse(feedback.getId(), feedback.getRating(), feedback.getText(),
                feedback.getCreatedAt(), feedback.getUpdatedAt());
    }
}
