package de.oth.swgigbackend.floor.persistence;

import de.oth.swgigbackend.floor.domain.DiningTable;
import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Stores tables and searches them by room, minimum capacity and active state. */
public interface DiningTableRepository extends JpaRepository<DiningTable, UUID> {
    List<DiningTable> findAllByRoomId(UUID roomId, Sort sort);

    Optional<DiningTable> findByIdAndRoomId(UUID id, UUID roomId);

    boolean existsByRoomIdAndLabelIgnoreCase(UUID roomId, String label);

    boolean existsByRoomIdAndLabelIgnoreCaseAndIdNot(UUID roomId, String label, UUID id);

    boolean existsByRoomIdAndActiveTrue(UUID roomId);

    // Loads the room names shown in the search results together with the page.
    @EntityGraph(attributePaths = "room")
    @Query("""
            select t from DiningTable t
            where (:roomId is null or t.room.id = :roomId)
                and (:minCapacity is null or t.capacity >= :minCapacity)
                and (:active is null or t.active = :active)
            """)
    Page<DiningTable> search(UUID roomId, Integer minCapacity, Boolean active, Pageable pageable);

    // Serializes everything that depends on the table's current state, e.g. two staff opening it at once.
    // No join fetch: it would lock the room too, after the table. Table edits lock the room first, so both could deadlock.
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select t from DiningTable t where t.id = :id")
    Optional<DiningTable> findByIdForUpdate(UUID id);
}
