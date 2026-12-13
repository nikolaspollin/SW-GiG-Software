package de.oth.swgigbackend.menu.domain;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.time.LocalTime;

import static org.assertj.core.api.Assertions.assertThat;

class ServingTimeWindowTests {
    // Include matching boundaries, post-midnight hours and windows lasting a full day.
    @ParameterizedTest
    @CsvSource({
            "12:00, 17:00, 12:00, 17:00, true",
            "12:00, 17:00, 11:59, 15:00, false",
            "12:00, 17:00, 17:00, 18:00, false",
            "18:00, 02:00, 23:00, 02:00, true",
            "18:00, 02:00, 00:30, 01:30, true",
            "18:00, 02:00, 00:30, 02:01, false",
            "18:00, 02:00, 17:00, 19:00, false",
            "08:00, 08:00, 08:00, 08:00, true",
            "08:00, 08:00, 07:00, 09:00, false"
    })
    void checksContainmentWithinOneMenuOccurrence(String menuStart, String menuEnd,
                                                 String categoryStart, String categoryEnd, boolean expected) {
        var menu = window(menuStart, menuEnd);
        assertThat(menu.contains(window(categoryStart, categoryEnd))).isEqualTo(expected);
    }

    private static ServingTimeWindow window(String start, String end) {
        return new ServingTimeWindow(LocalTime.parse(start), LocalTime.parse(end));
    }
}
