package de.oth.swgigbackend.order;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;
import java.util.UUID;

interface OrderRepository extends JpaRepository<CustomerOrder, UUID> {
    Optional<CustomerOrder> findBySessionIdAndSubmissionKey(UUID sessionId, UUID submissionKey);

    // Tables only see their own orders.
    Optional<CustomerOrder> findByIdAndSessionId(UUID id, UUID sessionId);
}
