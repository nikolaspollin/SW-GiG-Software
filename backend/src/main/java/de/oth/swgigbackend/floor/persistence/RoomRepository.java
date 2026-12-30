package de.oth.swgigbackend.floor.persistence;

import de.oth.swgigbackend.floor.domain.Room;
import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Stores the rooms of the restaurant. */
public interface RoomRepository extends JpaRepository<Room, UUID> {
    // Loads the tables with the rooms, because every response counts the active ones.
    @EntityGraph(attributePaths = "tables")
    @Query("select r from Room r where :active is null or r.active = :active")
    List<Room> findAllByActive(Boolean active, Sort sort);

    boolean existsByNameIgnoreCase(String name);

    boolean existsByNameIgnoreCaseAndIdNot(String name, UUID id);

    // Serializes retiring a room with adding or reactivating one of its tables.
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select r from Room r where r.id = :id")
    Optional<Room> findByIdForUpdate(UUID id);
}
