package de.oth.swgigbackend.dining.persistence;

import de.oth.swgigbackend.dining.domain.DiningSession;
import de.oth.swgigbackend.dining.domain.DiningSession.Status;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

/** Stores dining sessions and searches them by room, table, status and opening time. */
public interface DiningSessionRepository extends JpaRepository<DiningSession, UUID> {
    boolean existsByTableIdAndStatus(UUID tableId, Status status);

    // Loads table and room with the session, because every response shows both names.
    @EntityGraph(attributePaths = {"table", "table.room"})
    Optional<DiningSession> findWithTableById(UUID id);

    @EntityGraph(attributePaths = {"table", "table.room"})
    Optional<DiningSession> findFirstByTableIdAndStatus(UUID tableId, Status status);

    @EntityGraph(attributePaths = {"table", "table.room"})
    @Query("""
            select s from DiningSession s
            where (:roomId is null or s.table.room.id = :roomId)
                and (:tableId is null or s.table.id = :tableId)
                and (:status is null or s.status = :status)
                and (:openedFrom is null or s.openedAt >= :openedFrom)
                and (:openedUntil is null or s.openedAt < :openedUntil)
            """)
    Page<DiningSession> search(UUID roomId, UUID tableId, Status status, Instant openedFrom, Instant openedUntil,
                               Pageable pageable);
}
