package de.oth.swgigbackend.feedback.persistence;

import de.oth.swgigbackend.feedback.domain.Feedback;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface FeedbackRepository extends JpaRepository<Feedback, UUID> {
    List<Feedback> findBySessionIdAndDeletedFalseOrderByCreatedAtDesc(UUID sessionId);

    Optional<Feedback> findByIdAndSessionIdAndDeletedFalse(UUID id, UUID sessionId);
}
