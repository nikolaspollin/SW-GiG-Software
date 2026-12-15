package de.oth.swgigbackend.preparation.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;

import java.util.UUID;

/** Snapshot of one submitted item, including the extras and note for the station. */
@Embeddable
public record PreparationItem(
        @NotNull @Column(name = "order_item_id", nullable = false) UUID orderItemId,
        @NotNull UUID productId,
        @NotBlank String productName,
        @Positive int quantity,
        @Column(length = 2000) String extras,
        @Column(length = 500) String note) {}
