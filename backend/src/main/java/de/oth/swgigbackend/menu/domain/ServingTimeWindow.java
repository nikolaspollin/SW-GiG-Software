package de.oth.swgigbackend.menu.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;
import jakarta.validation.constraints.NotNull;

import java.time.Duration;
import java.time.LocalTime;

@Embeddable
// endTime <= startTime means the window ends on the following day (equal times mean 24 hours).
public record ServingTimeWindow(@NotNull @Column(nullable = false) LocalTime startTime,
                                @NotNull @Column(nullable = false) LocalTime endTime) {
    private static final long NANOS_PER_DAY = Duration.ofDays(1).toNanos();

    public boolean contains(ServingTimeWindow window) {
        // Measure from this window's start, so early hours can belong to the following day.
        long startOffset = Math.floorMod(window.startTime.toNanoOfDay() - startTime.toNanoOfDay(), NANOS_PER_DAY);
        return startOffset + window.durationNanos() <= durationNanos();
    }

    private long durationNanos() {
        long duration = endTime.toNanoOfDay() - startTime.toNanoOfDay();
        return duration > 0 ? duration : duration + NANOS_PER_DAY;
    }
}
