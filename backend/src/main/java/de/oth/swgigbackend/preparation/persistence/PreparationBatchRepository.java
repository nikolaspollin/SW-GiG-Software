package de.oth.swgigbackend.preparation.persistence;

import de.oth.swgigbackend.preparation.domain.PreparationBatch;
import de.oth.swgigbackend.preparation.domain.PreparationBatch.Status;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.util.Collection;
import java.util.Set;
import java.util.UUID;

public interface PreparationBatchRepository extends JpaRepository<PreparationBatch, UUID> {
    @Query("""
            select b from PreparationBatch b where b.stationId = :stationId
              and (:status is null or b.status = :status)
              and locate(lower(:product), lower(b.productName)) > 0
            order by b.createdAt desc, b.id
            """)
    Page<PreparationBatch> search(UUID stationId, Status status, String product, Pageable page);

    @Query("""
            select i.itemId from PreparationBatch b join b.items i
            where b.stationId = :stationId and b.status = APPROVED and i.itemId in :itemIds
            """)
    Set<UUID> approvedItems(UUID stationId, Collection<UUID> itemIds);
}
