package de.oth.swgigbackend.report.application;

import de.oth.swgigbackend.ai.AiClient;
import de.oth.swgigbackend.report.api.ReportDtos.ReportMetrics;
import de.oth.swgigbackend.report.domain.ReportAiSummary;
import de.oth.swgigbackend.report.domain.ReportFilter;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.json.JsonMapper;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.UUID;

/** Asks the AI service for a summary draft and sends only aggregated KPI values (US39). */
@Component
public class ReportSummaryAdvisor {
    public static final String PROMPT_VERSION = "report-summary-v1";
    private static final Logger log = LoggerFactory.getLogger(ReportSummaryAdvisor.class);

    private static final String INSTRUCTIONS = """
            Du schreibst eine kurze Zusammenfassung einer Restaurant-Auswertung für das Management auf Deutsch.
            Nutze ausschließlich die Zahlen aus den gelieferten Daten. Erfinde keine Zahlen, Namen oder Ursachen.
            Schreibe Anzahlen als ganze Zahl, Anteile als ganze Zahl mit " %", Zeiten mit einer Nachkommastelle
            und " s" sowie Mengen mit "×". Schreibe 2 bis 5 kurze Sätze zu den wichtigsten Aussagen und
            Auffälligkeiten. Nenne keine Personen und keine Tisch- oder Bestell-IDs.
            """;

    private final AiClient ai;
    private final JsonMapper json;

    public ReportSummaryAdvisor(AiClient ai, JsonMapper json) {
        this.ai = ai;
        this.json = json;
    }

    public String draft(UUID reportId, ReportMetrics metrics, LocalDate fromDate, LocalDate untilDate,
                        List<ReportFilter> filters) {
        try {
            var answer = ai.complete(INSTRUCTIONS, json.writeValueAsString(promptData(metrics, fromDate, untilDate, filters)));
            if (answer.length() > ReportAiSummary.MAX_TEXT_LENGTH) {
                log.warn("The AI summary for report {} is too long", reportId);
                throw unavailable();
            }
            return answer;
        } catch (AiClient.UnavailableException exception) {
            log.warn("No AI summary for report {}: {}", reportId, exception.getMessage());
            throw unavailable();
        }
    }

    private static Object promptData(ReportMetrics metrics, LocalDate fromDate, LocalDate untilDate,
                                     List<ReportFilter> filters) {
        var data = new LinkedHashMap<String, Object>();
        data.put("from", fromDate.toString());
        data.put("until", untilDate.toString());
        data.put("orderCount", metrics.orderCount());
        data.put("qrOrders", metrics.qrOrders());
        data.put("serviceOrders", metrics.serviceOrders());
        data.put("qrSharePercent", metrics.qrShare() == null ? null : Math.round(metrics.qrShare() * 100));
        data.put("timedOrderCount", metrics.timedOrderCount());
        data.put("averageTimeSeconds", metrics.averageDraftToSubmissionSeconds() == null ? null
                : Math.round(metrics.averageDraftToSubmissionSeconds() * 10) / 10.0);
        data.put("commonExtras", metrics.commonExtras().stream().map(extra -> {
            var row = new LinkedHashMap<String, Object>();
            row.put("name", extra.name());
            row.put("quantity", extra.quantity());
            row.put("orders", extra.orders());
            return row;
        }).toList());
        data.put("amendmentCount", metrics.amendmentCount());
        data.put("amendmentsByStatus", metrics.amendmentsByStatus().stream().map(total -> {
            var row = new LinkedHashMap<String, Object>();
            row.put("status", total.status());
            row.put("count", total.count());
            return row;
        }).toList());
        data.put("filteredBySource", filters.stream()
                .filter(filter -> filter.field() == ReportFilter.Field.SOURCE)
                .map(ReportFilter::value)
                .findFirst()
                .orElse(null));
        data.put("filteredByTable", filters.stream().anyMatch(filter -> filter.field() == ReportFilter.Field.TABLE));
        return data;
    }

    private static ResponseStatusException unavailable() {
        return new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,
                "Die KI-Zusammenfassung ist derzeit nicht verfügbar. Die Auswertung bleibt unverändert.");
    }
}
