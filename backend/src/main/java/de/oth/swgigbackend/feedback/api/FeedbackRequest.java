package de.oth.swgigbackend.feedback.api;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

public record FeedbackRequest(@NotNull @Min(1) @Max(5) Integer rating,
                              @Size(max = 1000) String text) {
}
