package de.oth.swgigbackend.order;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.UUID;

interface OrderReceiptRepository extends JpaRepository<OrderReceipt, UUID> {
}
