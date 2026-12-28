package de.oth.swgigbackend.report.application;

import de.oth.swgigbackend.email.EmailClient;
import de.oth.swgigbackend.report.api.ReportDtos.AmendmentStatusMetric;
import de.oth.swgigbackend.report.api.ReportDtos.ExtraMetric;
import de.oth.swgigbackend.report.api.ReportDtos.FilterView;
import de.oth.swgigbackend.report.api.ReportDtos.ReportDetail;
import de.oth.swgigbackend.report.api.ReportDtos.ReportMetrics;
import de.oth.swgigbackend.report.api.ReportDtos.ReportSummary;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClientResponseException;
import org.springframework.web.server.ResponseStatusException;

import java.text.NumberFormat;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

/** Sends a saved report with its current KPIs by email and turns delivery errors into API errors (US34). */
@Service
public class ReportNotificationService {
    private static final Logger log = LoggerFactory.getLogger(ReportNotificationService.class);
    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("dd.MM.yyyy", Locale.GERMANY);
    private static final Map<String, String> SOURCE_LABELS = Map.of("QR", "QR-Code", "SERVICE", "Service");
    private static final Map<String, String> STATUS_LABELS = Map.of(
            "PENDING", "Offen", "APPLIED", "Angewendet", "REJECTED", "Abgelehnt", "CANCELLED", "Storniert");

    private final ReportService reports;
    private final EmailClient emailClient;

    public ReportNotificationService(ReportService reports, EmailClient emailClient) {
        this.reports = reports;
        this.emailClient = emailClient;
    }

    // The report is loaded completely before the email call, so no database transaction waits on it.
    public void send(UUID reportId, String recipient, long version) {
        var detail = reports.get(reportId);
        if (detail.report().version() != version) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "Die Auswertung wurde geändert. Bitte öffne sie vor dem Versand erneut.");
        }
        try {
            emailClient.send(recipient, subject(detail.report()), text(detail));
        } catch (EmailClient.NotConfiguredException exception) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,
                    "Der E-Mail-Versand ist nicht eingerichtet.");
        } catch (RuntimeException exception) {
            log.warn("Report mail failed for {}: {}", reportId, reason(exception));
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY,
                    "Die E-Mail konnte nicht gesendet werden. Bitte erneut versuchen.");
        }
    }

    // Never the full message: responses of the email service can repeat the recipient's address.
    private static String reason(RuntimeException exception) {
        return switch (exception) {
            case RestClientResponseException response -> "HTTP " + response.getStatusCode().value();
            case ResourceAccessException access when access.getCause() != null ->
                    access.getCause().getClass().getSimpleName();
            default -> exception.getClass().getSimpleName();
        };
    }

    private static String subject(ReportSummary report) {
        return "Auswertung – " + singleLine(report.name()) + " (" + range(report) + ")";
    }

    private static String text(ReportDetail detail) {
        var report = detail.report();
        var metrics = detail.metrics();
        var text = new StringBuilder("Auswertung: ").append(singleLine(report.name())).append('\n')
                .append("Zeitraum: ").append(range(report)).append('\n')
                .append("Filter: ").append(filters(report.filters())).append('\n')
                .append("Erstellt von: ").append(report.ownerName()).append("\n\n");
        if (metrics.orderCount() == 0 && metrics.amendmentCount() == 0) {
            return text.append("Keine Daten im gewählten Zeitraum.\n").toString();
        }
        if (metrics.orderCount() == 0) {
            text.append("Bestellungen: Keine Daten\n")
                    .append("QR-Anteil: Keine Daten\n")
                    .append("Zeit bis zur Bestellung: Keine Daten\n")
                    .append("Häufige Extras: Keine Daten\n");
        } else {
            text.append("Bestellungen: ").append(metrics.orderCount()).append(" (")
                    .append(metrics.qrOrders()).append(" per QR-Code, ")
                    .append(metrics.serviceOrders()).append(" durch den Service)\n")
                    .append("QR-Anteil: ").append(share(metrics)).append('\n')
                    .append("Zeit bis zur Bestellung: ").append(duration(metrics)).append('\n')
                    .append("Häufige Extras:\n").append(extras(metrics.commonExtras()));
        }
        return text.append("Korrekturen: ").append(metrics.amendmentCount())
                .append(amendments(metrics.amendmentsByStatus()))
                .append("\n\nDiese Auswertung enthält nur zusammengefasste Kennzahlen.\n")
                .toString();
    }

    private static String range(ReportSummary report) {
        return range(report.fromDate(), report.untilDate());
    }

    private static String range(LocalDate fromDate, LocalDate untilDate) {
        return fromDate.equals(untilDate) ? DAY.format(fromDate)
                : DAY.format(fromDate) + " – " + DAY.format(untilDate);
    }

    private static String filters(List<FilterView> filters) {
        if (filters.isEmpty()) {
            return "Alle Bestellungen";
        }
        return filters.stream().map(filter -> switch (filter.field()) {
            case TABLE -> "Tisch: " + filter.value();
            case SOURCE -> "Quelle: " + SOURCE_LABELS.getOrDefault(filter.value(), filter.value());
        }).collect(Collectors.joining(" · "));
    }

    private static String share(ReportMetrics metrics) {
        if (metrics.qrShare() == null) {
            return "Keine Daten";
        }
        return Math.round(metrics.qrShare() * 100) + " % (" + metrics.qrOrders() + " von "
                + orders(metrics.orderCount()) + ")";
    }

    private static String duration(ReportMetrics metrics) {
        if (metrics.averageDraftToSubmissionSeconds() == null) {
            return "Keine Daten";
        }
        var format = NumberFormat.getNumberInstance(Locale.GERMANY);
        format.setMinimumFractionDigits(1);
        format.setMaximumFractionDigits(1);
        return format.format(metrics.averageDraftToSubmissionSeconds()) + " s (Durchschnitt aus "
                + orders(metrics.timedOrderCount()) + ")";
    }

    private static String extras(List<ExtraMetric> extras) {
        if (extras.isEmpty()) {
            return "  Keine Extras bestellt\n";
        }
        var text = new StringBuilder();
        for (int i = 0; i < extras.size(); i++) {
            var extra = extras.get(i);
            text.append("  ").append(i + 1).append(". ").append(extra.name()).append(" – ")
                    .append(extra.quantity()).append("× in ").append(orders(extra.orders())).append('\n');
        }
        return text.toString();
    }

    private static String orders(long count) {
        return count + (count == 1 ? " Bestellung" : " Bestellungen");
    }

    private static String amendments(List<AmendmentStatusMetric> statuses) {
        if (statuses.isEmpty()) {
            return "";
        }
        return " (" + statuses.stream()
                .map(status -> STATUS_LABELS.getOrDefault(status.status(), status.status()) + ": " + status.count())
                .collect(Collectors.joining(", ")) + ")";
    }

    // A line break in the name would break the mail subject.
    private static String singleLine(String value) {
        return value.replaceAll("\\R+", " ").strip();
    }
}
