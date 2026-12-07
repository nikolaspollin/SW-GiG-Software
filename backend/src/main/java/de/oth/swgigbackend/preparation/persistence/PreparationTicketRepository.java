package de.oth.swgigbackend.preparation.persistence;

import de.oth.swgigbackend.preparation.domain.PreparationTicket;
import de.oth.swgigbackend.preparation.domain.PreparationTicket.Status;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.util.Collection;
import java.util.List;
import java.util.UUID;

public interface PreparationTicketRepository extends JpaRepository<PreparationTicket, UUID> {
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
