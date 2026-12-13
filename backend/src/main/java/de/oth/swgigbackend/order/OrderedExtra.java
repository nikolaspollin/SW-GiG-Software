package de.oth.swgigbackend.order;

import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;

import java.math.BigDecimal;
import java.util.UUID;

/** Snapshot of an extra as it was priced when the order was submitted. Quantity is per serving. */
@Embeddable
record OrderedExtra(
        @Column(name = "extra_id", nullable = false) UUID extraId,
        @Column(nullable = false) String name,
        @Column(nullable = false) int quantity,
        @Column(nullable = false, precision = 12, scale = 2) BigDecimal surcharge) {}
