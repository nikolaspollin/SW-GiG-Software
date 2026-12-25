package de.oth.swgigbackend.order;

import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;

import java.util.UUID;

/** Requested change of one ordered item and what applied before. Quantity 0 removes the item. */
@Embeddable
public record AmendmentChange(
        @Column(name = "order_item_id", nullable = false) UUID itemId,
        @Column(nullable = false) String productName,
        @Column(nullable = false) int previousQuantity,
        @Column(nullable = false, length = 500) String previousNote,
        @Column(nullable = false) int quantity,
        @Column(nullable = false, length = 500) String note) {

    String describe() {
        var text = new StringBuilder(productName).append(": ");
        if (quantity == 0) {
            return text.append(previousQuantity).append(" × entfernt").toString();
        }
        if (quantity != previousQuantity) {
            text.append(previousQuantity).append(" × → ");
        }
        text.append(quantity).append(" ×");
        if (!note.equals(previousNote)) {
            text.append(note.isEmpty() ? ", ohne Notiz" : ", Notiz: " + note);
        }
        return text.toString();
    }
}
