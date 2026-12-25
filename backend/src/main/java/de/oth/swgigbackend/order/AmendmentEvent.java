package de.oth.swgigbackend.order;

import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import org.hibernate.Length;

import java.time.Instant;

/** One step of an amendment, so staff can still see what was requested before an edit. */
@Embeddable
public record AmendmentEvent(
        @Enumerated(EnumType.STRING) @Column(nullable = false) Action action,
        @Column(nullable = false) String author,
        @Column(name = "happened_at", nullable = false) Instant at,
        @Column(nullable = false, length = 500) String reason,
        // The changes as text, since an edit replaces them
        @Column(nullable = false, length = Length.LONG32) String details) {

    public enum Action { CREATED, EDITED, APPROVED, REJECTED, APPLIED, CANCELLED }
}
