package de.oth.swgigbackend.report.application;

import de.oth.swgigbackend.report.api.ReportDtos.AmendmentStatusMetric;
import de.oth.swgigbackend.report.api.ReportDtos.ExtraMetric;
import de.oth.swgigbackend.report.api.ReportDtos.ReportMetrics;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class SummaryMetricCheckTests {
    private final SummaryMetricCheck check = new SummaryMetricCheck();
    private final LocalDate from = LocalDate.of(2026, 12, 1);
    private final LocalDate until = LocalDate.of(2026, 12, 7);
    private final ReportMetrics metrics = new ReportMetrics(6, 4, 2, 4.0 / 6.0, 5, 3.4,
            List.of(new ExtraMetric("Käse", 7, 4), new ExtraMetric("Sahne", 3, 2)), 3,
            List.of(new AmendmentStatusMetric("PENDING", 1), new AmendmentStatusMetric("APPLIED", 2)));

    @Test
    void acceptsNumbersThatMatchTheMetrics() {
        String text = """
                Im Zeitraum 01.12.2026 bis 07.12.2026 gab es 6 Bestellungen, davon 4 per QR-Code (67 %) und
                2 durch den Service. Die durchschnittliche Zeit lag bei 3,4 s. Käse wurde 7× in 4 Bestellungen
                gewählt, Sahne 3× in 2 Bestellungen. Es gab 3 Korrekturen (1 offen, 2 angewendet).
                """;
        assertThat(check.mismatches(text, metrics, from, until)).isEmpty();
    }

    @Test
    void acceptsDecimalCommaAndPointAndOneDecimalPercent() {
        assertThat(check.mismatches("66,7 % und 3.4 s bei 4 Bestellungen.", metrics, from, until)).isEmpty();
        assertThat(check.mismatches("66.7 % und 3,40 s.", metrics, from, until)).isEmpty();
    }

    @Test
    void rejectsWrongPercentagesTimesCountsAndQuantities() {
        assertThat(check.mismatches("99 % der Bestellungen waren QR.", metrics, from, until))
                .containsExactly("99 %");
        assertThat(check.mismatches("Die Zeit lag bei 7,0 s.", metrics, from, until))
                .containsExactly("7,0 s");
        assertThat(check.mismatches("Es gab 8 Bestellungen.", metrics, from, until))
                .containsExactly("8");
        assertThat(check.mismatches("Käse wurde 8× gewählt.", metrics, from, until))
                .containsExactly("8 ×");
        assertThat(check.mismatches("99 % und 42.", metrics, from, until))
                .containsExactly("99 %", "42");
    }

    @Test
    void rejectsSwappedOrderCounts() {
        assertThat(check.mismatches("4 QR-Bestellungen und 2 Service-Bestellungen.",
                metrics, from, until)).isEmpty();
        assertThat(check.mismatches("Es gab 4 Bestellungen.", metrics, from, until)).containsExactly("4");
        assertThat(check.mismatches("6 Bestellungen, davon 2 per QR-Code und 4 durch den Service.",
                metrics, from, until)).containsExactly("2", "4");
    }

    @Test
    void rejectsPercentagesAndTimesWhenTheReportHasNoDataForThem() {
        var empty = new ReportMetrics(0, 0, 0, null, 0, null, List.of(), 0, List.of());
        assertThat(check.mismatches("Im Zeitraum 01.12.2026 bis 07.12.2026 gab es 0 Bestellungen.",
                empty, from, until)).isEmpty();
        assertThat(check.mismatches("Der QR-Anteil lag bei 0 %.", empty, from, until))
                .containsExactly("0 %");
        assertThat(check.mismatches("Die Zeit lag bei 0,0 s.", empty, from, until))
                .containsExactly("0,0 s");
    }

    @Test
    void acceptsOnlyDatesAtTheStartAndEndOfTheReport() {
        assertThat(check.mismatches("Vom 1.12. bis 7.12.", metrics, from, until)).isEmpty();
        assertThat(check.mismatches("Am 01.12.2026 und 2026-12-07 war es gut.", metrics, from, until)).isEmpty();
        assertThat(check.mismatches("Am 24.12.2026 waren es 6 Bestellungen.", metrics, from, until))
                .containsExactly("24.12.2026");
        assertThat(check.mismatches("Am 2026-12-24 waren es 6 Bestellungen.", metrics, from, until))
                .containsExactly("2026-12-24");
    }
}
