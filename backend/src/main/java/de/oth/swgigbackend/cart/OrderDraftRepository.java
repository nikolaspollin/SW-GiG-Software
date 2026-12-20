package de.oth.swgigbackend.cart;

import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

interface OrderDraftRepository extends JpaRepository<OrderDraft, UUID> {
    Optional<OrderDraft> findBySessionId(UUID sessionId);

    // Loads the items too, because the table overview counts them. Carts emptied by an order are left out.
    @Query("select distinct d from OrderDraft d join fetch d.items where d.sessionId in :sessionIds")
    List<OrderDraft> findFilledBySessionIds(@Param("sessionIds") Collection<UUID> sessionIds);

    // Guests at the same table share one cart, so changes to it are serialized.
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select d from OrderDraft d where d.sessionId = :sessionId")
    Optional<OrderDraft> lockBySessionId(@Param("sessionId") UUID sessionId);
}
