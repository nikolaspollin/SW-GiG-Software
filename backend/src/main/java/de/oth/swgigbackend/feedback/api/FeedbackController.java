package de.oth.swgigbackend.feedback.api;

import de.oth.swgigbackend.cart.GuestSessionAccess;
import de.oth.swgigbackend.feedback.application.FeedbackService;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/feedback")
@PreAuthorize("permitAll()")
public class FeedbackController {
    private final FeedbackService feedbackService;

    public FeedbackController(FeedbackService feedbackService) {
        this.feedbackService = feedbackService;
    }

    @ModelAttribute
    void disableCaching(HttpServletResponse response) {
        response.setHeader(HttpHeaders.CACHE_CONTROL, "no-store");
    }

    @GetMapping("/current")
    public List<FeedbackResponse> getFeedback(
            @RequestHeader(value = HttpHeaders.AUTHORIZATION, required = false) String authorization) {
        return feedbackService.list(token(authorization));
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public FeedbackResponse createFeedback(
            @RequestHeader(value = HttpHeaders.AUTHORIZATION, required = false) String authorization,
            @Valid @RequestBody FeedbackRequest request) {
        return feedbackService.create(token(authorization), request);
    }

    @PutMapping("/{feedbackId}")
    public FeedbackResponse updateFeedback(
            @RequestHeader(value = HttpHeaders.AUTHORIZATION, required = false) String authorization,
            @PathVariable UUID feedbackId,
            @Valid @RequestBody FeedbackRequest request) {
        return feedbackService.update(token(authorization), feedbackId, request);
    }

    @DeleteMapping("/{feedbackId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void deleteFeedback(
            @RequestHeader(value = HttpHeaders.AUTHORIZATION, required = false) String authorization,
            @PathVariable UUID feedbackId) {
        feedbackService.delete(token(authorization), feedbackId);
    }

    private static String token(String authorization) {
        return GuestSessionAccess.bearerToken(authorization);
    }
}
