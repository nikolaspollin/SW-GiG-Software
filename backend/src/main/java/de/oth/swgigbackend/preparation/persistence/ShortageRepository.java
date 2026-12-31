package de.oth.swgigbackend.preparation.persistence;

import de.oth.swgigbackend.preparation.domain.Shortage;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.util.Optional;
import java.util.UUID;

public interface ShortageRepository extends JpaRepository<Shortage, UUID> {
    @Query("select s.orderId from Shortage s where s.id = :id")
    Optional<UUID> findOrderId(UUID id);

    @Query("""
            select s from Shortage s
            where (:status is null or s.status = :status)
              and locate(lower(:tableName), lower(s.tableName)) > 0
            """)
    Page<Shortage> search(String tableName, Shortage.Status status, Pageable page);
}
