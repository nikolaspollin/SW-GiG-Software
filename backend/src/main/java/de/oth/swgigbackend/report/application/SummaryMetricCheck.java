package de.oth.swgigbackend.report.application;

import de.oth.swgigbackend.report.api.ReportDtos.ReportMetrics;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Checks that the numbers in a summary text match the frozen report snapshot (US39). */
@Component
public class SummaryMetricCheck {
    private static final Pattern GERMAN_DATE = Pattern.compile("(?<!\\d)(\\d{1,2})\\.(\\d{1,2})\\.(\\d{2,4})?(?!\\d)");
    private static final Pattern ISO_DATE = Pattern.compile("\\b(\\d{4})-(\\d{2})-(\\d{2})\\b");
    private static final Pattern CLAIMS = Pattern.compile(
            "(?iu)(-?\\d+(?:[.,]\\d+)?)(?:\\s*(%|prozent\\b|sekunden?|sek\\.?|s(?![a-zäöüß])|×|x(?![a-zäöüß])|mal(?![a-zäöüß])))?");
    private static final Pattern ORDER_SOURCE = Pattern.compile(
            "(?:bestellung(?:en)? )?(?:(?:per|über|via|durch|vom|im) (?:den )?)?(qr|service)(?:bestellungen)?\\b");
    private static final BigDecimal HUNDRED = BigDecimal.valueOf(100);

    /** Returns every numeric claim that does not fit the metrics. An empty list means it fits. */
    public List<String> mismatches(String text, ReportMetrics metrics, LocalDate fromDate, LocalDate untilDate) {
        var counts = new HashSet<BigDecimal>();
        counts.add(value(metrics.orderCount()));
        counts.add(value(metrics.qrOrders()));
        counts.add(value(metrics.serviceOrders()));
        counts.add(value(metrics.timedOrderCount()));
        counts.add(value(metrics.amendmentCount()));
        metrics.commonExtras().forEach(extra -> {
            counts.add(value(extra.quantity()));
            counts.add(value(extra.orders()));
        });
        metrics.amendmentsByStatus().forEach(total -> counts.add(value(total.count())));

        var percents = new HashSet<BigDecimal>();
        if (metrics.qrShare() != null) {
            var percent = BigDecimal.valueOf(metrics.qrShare()).multiply(HUNDRED);
            percents.add(percent.setScale(0, RoundingMode.HALF_UP));
            percents.add(percent.setScale(1, RoundingMode.HALF_UP));
        }
        BigDecimal averageSeconds = metrics.averageDraftToSubmissionSeconds() == null ? null
                : BigDecimal.valueOf(metrics.averageDraftToSubmissionSeconds()).setScale(1, RoundingMode.HALF_UP);
        var quantities = new HashSet<BigDecimal>();
        metrics.commonExtras().forEach(extra -> quantities.add(value(extra.quantity())));

        var wrong = new ArrayList<String>();
        var withoutDates = removeDates(text, fromDate, untilDate, wrong)
                .replace('−', '-').replaceAll("(?U)\\s+", " ");
        var matcher = CLAIMS.matcher(withoutDates);
        while (matcher.find()) {
            var raw = matcher.group(1);
            var unit = matcher.group(2) == null ? "" : matcher.group(2).toLowerCase(Locale.ROOT);
            var number = new BigDecimal(raw.replace(',', '.'));
            boolean fits;
            if (unit.equals("%") || unit.equals("prozent")) {
                fits = contains(percents, number);
            } else if (unit.startsWith("s")) {
                fits = averageSeconds != null && averageSeconds.compareTo(number) == 0;
            } else if (unit.equals("×") || unit.equals("x") || unit.equals("mal")) {
                fits = contains(quantities, number);
            } else {
                fits = matchesCount(number, withoutDates, matcher, metrics, counts);
            }
            if (!fits) {
                var claim = unit.isEmpty() ? raw : raw + " " + matcher.group(2);
                if (!wrong.contains(claim)) wrong.add(claim);
            }
        }
        return wrong;
    }

    private static String removeDates(String text, LocalDate from, LocalDate until, List<String> wrong) {
        var result = new StringBuilder();
        var german = GERMAN_DATE.matcher(text);
        while (german.find()) {
            var month = Integer.parseInt(german.group(2));
            var day = Integer.parseInt(german.group(1));
            boolean matches;
            if (german.group(3) == null) {
                matches = (month == from.getMonthValue() && day == from.getDayOfMonth())
                        || (month == until.getMonthValue() && day == until.getDayOfMonth());
            } else {
                var year = Integer.parseInt(german.group(3));
                var date = date(year < 100 ? 2000 + year : year, german.group(2), german.group(1));
                matches = date.equals(from) || date.equals(until);
            }
            if (!matches) wrong.add(german.group());
            german.appendReplacement(result, " ");
        }
        german.appendTail(result);
        var iso = ISO_DATE.matcher(result.toString());
        var cleared = new StringBuilder();
        while (iso.find()) {
            var date = date(Integer.parseInt(iso.group(1)), iso.group(2), iso.group(3));
            if (!date.equals(from) && !date.equals(until)) wrong.add(iso.group());
            iso.appendReplacement(cleared, " ");
        }
        iso.appendTail(cleared);
        return cleared.toString();
    }

    private static LocalDate date(int year, String month, String day) {
        try {
            return LocalDate.of(year, Integer.parseInt(month), Integer.parseInt(day));
        } catch (RuntimeException exception) {
            return LocalDate.MIN;
        }
    }

    private static boolean contains(Set<BigDecimal> allowed, BigDecimal number) {
        return allowed.stream().anyMatch(allowedValue -> allowedValue.compareTo(number) == 0);
    }

    private static BigDecimal value(long number) {
        return BigDecimal.valueOf(number);
    }

    private static boolean matchesCount(BigDecimal number, String text, Matcher claim,
                                        ReportMetrics metrics, Set<BigDecimal> counts) {
        var suffix = text.substring(claim.end()).stripLeading().toLowerCase(Locale.ROOT);
        var source = ORDER_SOURCE.matcher(suffix);
        if (source.lookingAt()) {
            long orders = source.group(1).equals("qr") ? metrics.qrOrders() : metrics.serviceOrders();
            return number.compareTo(value(orders)) == 0;
        }
        if (suffix.startsWith("korrektur")) return number.compareTo(value(metrics.amendmentCount())) == 0;
        if (suffix.startsWith("bestellung")) {
            // Extras and measured times can refer to a subset of orders.
            var before = text.substring(0, claim.start()).toLowerCase(Locale.ROOT);
            if (!before.endsWith("in ") && !before.endsWith("bei ")) {
                return number.compareTo(value(metrics.orderCount())) == 0;
            }
        }
        return contains(counts, number);
    }
}
