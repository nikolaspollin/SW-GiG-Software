package de.oth.swgigbackend.feedback.application;

import de.oth.swgigbackend.cart.GuestSessionAccess;
import de.oth.swgigbackend.feedback.api.FeedbackRequest;
import de.oth.swgigbackend.feedback.api.FeedbackResponse;
import de.oth.swgigbackend.feedback.domain.Feedback;
import de.oth.swgigbackend.feedback.persistence.FeedbackRepository;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;
import java.util.UUID;

@Service
public class FeedbackService {
    private final FeedbackRepository feedbacks;
    private final GuestSessionAccess guestSessions;

    public FeedbackService(FeedbackRepository feedbacks, GuestSessionAccess guestSessions) {
        this.feedbacks = feedbacks;
        this.guestSessions = guestSessions;
    }

    @Transactional(readOnly = true)
    public List<FeedbackResponse> list(String token) {
        var sessionId = guestSessions.requireOpenSession(token).id();
        return feedbacks.findBySessionIdAndDeletedFalseOrderByCreatedAtDesc(sessionId).stream()
                .map(FeedbackResponse::from)
                .toList();
    }

    @Transactional
    public FeedbackResponse create(String token, FeedbackRequest request) {
        var session = guestSessions.requireOpenSession(token);
        var feedback = feedbacks.save(new Feedback(session.id(), session.tableName(), request.rating(),
                normalizeText(request.text())));
        return FeedbackResponse.from(feedback);
    }

    @Transactional
    public FeedbackResponse update(String token, UUID id, FeedbackRequest request) {
        var sessionId = guestSessions.requireOpenSession(token).id();
        var feedback = findOwned(id, sessionId);
        feedback.change(request.rating(), normalizeText(request.text()));
        return FeedbackResponse.from(feedback);
    }

    @Transactional
    public void delete(String token, UUID id) {
        var sessionId = guestSessions.requireOpenSession(token).id();
        findOwned(id, sessionId).delete();
    }

    private Feedback findOwned(UUID id, UUID sessionId) {
        return feedbacks.findByIdAndSessionIdAndDeletedFalse(id, sessionId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Feedback not found."));
    }

    private static String normalizeText(String text) {
        if (text == null) {
            return null;
        }
        var trimmed = text.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }
}
