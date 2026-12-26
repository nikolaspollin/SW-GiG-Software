package de.oth.swgigbackend.feedback.persistence;

import de.oth.swgigbackend.feedback.domain.FeedbackFollowUp;
import de.oth.swgigbackend.feedback.domain.FeedbackFollowUp.Status;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.util.Collection;
import java.util.List;
import java.util.UUID;

public interface FeedbackFollowUpRepository extends JpaRepository<FeedbackFollowUp, UUID> {
    @EntityGraph(attributePaths = {"feedback", "assignee"})
    List<FeedbackFollowUp> findByFeedbackIdInOrderByDueDateAscIdAsc(Collection<UUID> feedbackIds);

    @EntityGraph(attributePaths = {"feedback", "assignee"})
    @Query("""
            select f from FeedbackFollowUp f
            where f.status in :statuses
              and (:assigneeId is null or f.assignee.id = :assigneeId)
              and (:feedbackId is null or f.feedback.id = :feedbackId)
              and f.feedback.deleted = false
            """)
    Page<FeedbackFollowUp> search(Collection<Status> statuses, UUID assigneeId, UUID feedbackId, Pageable pageable);
}
