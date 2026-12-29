package de.oth.swgigbackend.preparation.persistence;

import de.oth.swgigbackend.preparation.domain.PreparationTicket;
import de.oth.swgigbackend.preparation.domain.PreparationTicket.Status;
import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface PreparationTicketRepository extends JpaRepository<PreparationTicket, UUID> {
    @EntityGraph(attributePaths = "station")
    @Query("""
            select t from PreparationTicket t
            where (:stationId is null or t.station.id = :stationId)
              and t.status in :statuses
              and locate(lower(:tableName), lower(t.tableName)) > 0
              and (:fromTime is null or t.submittedAt >= :fromTime)
              and (:untilTime is null or t.submittedAt < :untilTime)
            order by t.submittedAt, t.id
            """)
    Page<PreparationTicket> search(UUID stationId, Collection<Status> statuses, String tableName,
                                   Instant fromTime, Instant untilTime, Pageable pageable);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select t from PreparationTicket t where t.id = :id")
    Optional<PreparationTicket> findByIdForUpdate(UUID id);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select t from PreparationTicket t where t.id in :ids order by t.id")
    List<PreparationTicket> findAllByIdForUpdate(Collection<UUID> ids);

    // Always in the same order, so two transactions cannot block each other.
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select t from PreparationTicket t where t.orderId = :orderId order by t.id")
    List<PreparationTicket> findByOrderIdForUpdate(UUID orderId);

    @Query("select distinct t.status from PreparationTicket t where t.orderId = :orderId")
    List<Status> findStatusesByOrderId(UUID orderId);

    long countByStationIdAndStatusIn(UUID stationId, Collection<Status> statuses);

    @Query("""
            select t.station.id as stationId, count(t) as openTickets from PreparationTicket t
            where t.station.id in :stationIds and t.status in :statuses
            group by t.station.id
            """)
    List<StationWorkload> countOpenTicketsByStation(Collection<UUID> stationIds, Collection<Status> statuses);

    interface StationWorkload {
        UUID getStationId();
        long getOpenTickets();
    }
}
