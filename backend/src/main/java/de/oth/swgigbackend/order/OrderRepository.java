package de.oth.swgigbackend.order;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

interface OrderRepository extends JpaRepository<CustomerOrder, UUID> {
    Optional<CustomerOrder> findBySessionIdAndSubmissionKey(UUID sessionId, UUID submissionKey);

    List<CustomerOrder> findBySessionIdOrderBySubmittedAtDesc(UUID sessionId);

    // Tables only see their own orders.
    Optional<CustomerOrder> findByIdAndSessionId(UUID id, UUID sessionId);
}
