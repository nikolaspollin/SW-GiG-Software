package de.oth.swgigbackend.feedback.persistence;

import de.oth.swgigbackend.feedback.domain.Feedback;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface FeedbackRepository extends JpaRepository<Feedback, UUID> {
    List<Feedback> findBySessionIdAndDeletedFalseOrderByCreatedAtDesc(UUID sessionId);

    Optional<Feedback> findByIdAndSessionIdAndDeletedFalse(UUID id, UUID sessionId);

    Optional<Feedback> findByIdAndDeletedFalse(UUID id);

    @Query("""
            select f from Feedback f
            where f.deleted = false
              and (:rating is null or f.rating = :rating)
              and (:tableName = '' or locate(lower(:tableName), lower(coalesce(f.tableName, ''))) > 0)
              and (:fromTime is null or f.createdAt >= :fromTime)
              and (:untilTime is null or f.createdAt < :untilTime)
            """)
    Page<Feedback> search(Integer rating, String tableName, Instant fromTime, Instant untilTime, Pageable pageable);
}
