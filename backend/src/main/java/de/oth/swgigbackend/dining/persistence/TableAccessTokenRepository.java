package de.oth.swgigbackend.dining.persistence;

import de.oth.swgigbackend.dining.domain.DiningSession.Status;
import de.oth.swgigbackend.dining.domain.TableAccessToken;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Stores the QR access tokens of the dining sessions and finds the token a guest presents. */
public interface TableAccessTokenRepository extends JpaRepository<TableAccessToken, UUID> {
    // Loads session, table and room with the token, because the responses and the guest check need all three.
    @EntityGraph(attributePaths = {"session", "session.table", "session.table.room"})
    Optional<TableAccessToken> findWithSessionById(UUID id);

    @EntityGraph(attributePaths = {"session", "session.table", "session.table.room"})
    Optional<TableAccessToken> findByValue(String value);

    @EntityGraph(attributePaths = {"session", "session.table", "session.table.room"})
    List<TableAccessToken> findBySessionIdAndRevokedAtIsNull(UUID sessionId);

    // A token is active while nobody revoked it and its session is still open.
    @EntityGraph(attributePaths = {"session", "session.table", "session.table.room"})
    @Query("""
            select t from TableAccessToken t
            where (:roomId is null or t.session.table.room.id = :roomId)
                and (:tableId is null or t.session.table.id = :tableId)
                and (:sessionId is null or t.session.id = :sessionId)
                and (:active is null
                    or (:active = true and t.revokedAt is null and t.session.status = :open)
                    or (:active = false and (t.revokedAt is not null or t.session.status <> :open)))
            """)
    Page<TableAccessToken> search(UUID roomId, UUID tableId, UUID sessionId, Boolean active, Status open,
                                  Pageable pageable);
}
