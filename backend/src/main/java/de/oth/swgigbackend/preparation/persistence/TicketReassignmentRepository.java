package de.oth.swgigbackend.preparation.persistence;

import de.oth.swgigbackend.preparation.domain.TicketReassignment;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.UUID;

public interface TicketReassignmentRepository extends JpaRepository<TicketReassignment, UUID> {}
