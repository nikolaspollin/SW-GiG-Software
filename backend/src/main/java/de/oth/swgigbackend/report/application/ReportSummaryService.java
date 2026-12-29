package de.oth.swgigbackend.report.application;

import de.oth.swgigbackend.report.api.ReportDtos.FilterView;
import de.oth.swgigbackend.report.api.ReportDtos.ReportMetrics;
import de.oth.swgigbackend.report.api.ReportSummaryDtos.SnapshotView;
import de.oth.swgigbackend.report.api.ReportSummaryDtos.SummaryView;
import de.oth.swgigbackend.report.domain.ReportAiSummary;
import de.oth.swgigbackend.report.domain.ReportFilter;
import de.oth.swgigbackend.report.domain.ReportSnapshot;
import de.oth.swgigbackend.report.domain.SavedReport;
import de.oth.swgigbackend.report.domain.SummaryStatus;
import de.oth.swgigbackend.report.persistence.ReportAiSummaryRepository;
import de.oth.swgigbackend.report.persistence.SavedReportRepository;
import de.oth.swgigbackend.staff.domain.Staff;
import de.oth.swgigbackend.staff.persistence.StaffRepository;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.json.JsonMapper;

import java.time.LocalDate;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/** Lets managers create, search, edit, approve and delete AI summaries of saved reports (US39). */
@Service
public class ReportSummaryService {
    private static final Set<String> SORTABLE = Set.of("createdAt", "updatedAt");
    private static final int MAX_PAGE_SIZE = 50;

    private final SavedReportRepository reports;
    private final ReportAiSummaryRepository summaries;
    private final StaffRepository staff;
    private final ReportMetricsService metrics;
    private final ReportSummaryAdvisor advisor;
    private final SummaryMetricCheck numberCheck;
    private final JsonMapper json;
    private final TransactionTemplate transaction;

    public ReportSummaryService(SavedReportRepository reports, ReportAiSummaryRepository summaries,
                                StaffRepository staff, ReportMetricsService metrics, ReportSummaryAdvisor advisor,
                                SummaryMetricCheck numberCheck, JsonMapper json, TransactionTemplate transaction) {
        this.reports = reports;
        this.summaries = summaries;
        this.staff = staff;
        this.metrics = metrics;
        this.advisor = advisor;
        this.numberCheck = numberCheck;
        this.json = json;
        this.transaction = transaction;
    }

    /** Reads the report and calls the AI outside a database transaction, so no locks wait on the provider. */
    public SummaryView generate(UUID reportId, UUID managerId) {
        var prepared = transaction.execute(status -> prepare(reportId));
        if (prepared == null) throw new IllegalStateException("Report snapshot could not be prepared");
        var text = advisor.draft(reportId, prepared.metrics(), prepared.fromDate(), prepared.untilDate(),
                prepared.filters());
        return transaction.execute(status -> saveDraft(reportId, managerId, prepared, text));
    }

    @Transactional(readOnly = true)
    public Page<SummaryView> search(UUID reportId, SummaryStatus status, String query, Pageable pageable) {
        if (pageable.getPageSize() > MAX_PAGE_SIZE) {
            throw badRequest("Pro Seite sind höchstens 50 Zusammenfassungen erlaubt.");
        }
        var search = query == null ? "" : query.strip();
        if (search.length() > 120) {
            throw badRequest("Der Suchbegriff darf höchstens 120 Zeichen lang sein.");
        }
        return summaries.search(reportId, status, search, withTieBreakers(pageable)).map(this::view);
    }

    @Transactional(readOnly = true)
    public SummaryView get(UUID id) {
        return view(requireSummary(id));
    }

    @Transactional
    public SummaryView edit(UUID id, String text, long version) {
        var summary = requireSummary(id);
        requireVersion(summary, version);
        if (summary.getStatus() == SummaryStatus.APPROVED) {
            throw conflict("Freigegebene Zusammenfassungen können nicht mehr bearbeitet werden.");
        }
        summary.editText(text.strip());
        return view(summaries.saveAndFlush(summary));
    }

    @Transactional
    public SummaryView approve(UUID id, long version, UUID managerId) {
        var summary = requireSummary(id);
        requireVersion(summary, version);
        if (summary.getStatus() == SummaryStatus.APPROVED) {
            throw conflict("Die Zusammenfassung wurde bereits freigegeben.");
        }
        var snapshot = summary.getSnapshot();
        var wrong = numberCheck.mismatches(summary.getText(), metricsOf(snapshot), snapshot.getFromDate(),
                snapshot.getUntilDate());
        if (!wrong.isEmpty()) {
            throw conflict("Die Zusammenfassung passt nicht zu den Kennzahlen (" + String.join(", ", wrong)
                    + "). Bitte korrigiere den Entwurf.");
        }
        summary.approve(requireManager(managerId));
        return view(summaries.saveAndFlush(summary));
    }

    @Transactional
    public void delete(UUID id, Long version) {
        var summary = requireSummary(id);
        if (version != null) requireVersion(summary, version);
        summaries.delete(summary);
        summaries.flush();
    }

    private PreparedSnapshot prepare(UUID reportId) {
        var report = requireReport(reportId);
        var metrics = this.metrics.calculate(report);
        var filters = report.getFilters();
        return new PreparedSnapshot(report.getVersion(), report.getFromDate(), report.getUntilDate(), filters, metrics,
                json.writeValueAsString(filters.stream().map(filter -> new FilterView(filter.field(), filter.value())).toList()),
                json.writeValueAsString(metrics));
    }

    private SummaryView saveDraft(UUID reportId, UUID managerId, PreparedSnapshot prepared, String text) {
        var report = requireReport(reportId);
        var snapshot = new ReportSnapshot(report, prepared.reportVersion(), prepared.fromDate(), prepared.untilDate(),
                prepared.filtersJson(), prepared.metricsJson());
        var summary = new ReportAiSummary(report, snapshot, ReportSummaryAdvisor.PROMPT_VERSION, text,
                requireManager(managerId));
        return view(summaries.saveAndFlush(summary));
    }

    private SummaryView view(ReportAiSummary summary) {
        var snapshot = summary.getSnapshot();
        var filters = List.of(json.readValue(snapshot.getFiltersJson(), FilterView[].class));
        var snapshotView = new SnapshotView(snapshot.getId(), snapshot.getReportVersion(), snapshot.getFromDate(),
                snapshot.getUntilDate(), filters, metricsOf(snapshot), snapshot.getCreatedAt());
        return new SummaryView(summary.getId(), summary.getVersion(), summary.getReport().getId(),
                summary.getReport().getName(), summary.getStatus(), summary.getPromptVersion(), summary.getText(),
                snapshotView, summary.getCreatedAt(), summary.getUpdatedAt(), summary.getApprovedAt());
    }

    private ReportMetrics metricsOf(ReportSnapshot snapshot) {
        return json.readValue(snapshot.getMetricsJson(), ReportMetrics.class);
    }

    private SavedReport requireReport(UUID id) {
        return reports.findById(id).orElseThrow(() ->
                new ResponseStatusException(HttpStatus.NOT_FOUND, "Die Auswertung wurde nicht gefunden."));
    }

    private ReportAiSummary requireSummary(UUID id) {
        return summaries.findById(id).orElseThrow(() ->
                new ResponseStatusException(HttpStatus.NOT_FOUND, "Die Zusammenfassung wurde nicht gefunden."));
    }

    private Staff requireManager(UUID managerId) {
        return staff.findById(managerId).orElseThrow(() ->
                new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Bitte melde dich erneut an."));
    }

    private static void requireVersion(ReportAiSummary summary, long version) {
        if (summary.getVersion() != version) {
            throw conflict("Die Zusammenfassung wurde inzwischen geändert. Bitte aktualisieren und erneut versuchen.");
        }
    }

    private static Pageable withTieBreakers(Pageable pageable) {
        var sort = pageable.getSort();
        if (sort.isUnsorted()) {
            return PageRequest.of(pageable.getPageNumber(), pageable.getPageSize(),
                    Sort.by(Sort.Order.desc("createdAt"), Sort.Order.asc("id")));
        }
        var sorted = Sort.unsorted();
        for (var order : sort) {
            if (!SORTABLE.contains(order.getProperty())) {
                throw badRequest("Zusammenfassungen lassen sich nach createdAt oder updatedAt sortieren.");
            }
            sorted = sorted.and(Sort.by(order));
        }
        return PageRequest.of(pageable.getPageNumber(), pageable.getPageSize(),
                sorted.and(Sort.by(Sort.Order.desc("createdAt"), Sort.Order.asc("id"))));
    }

    private static ResponseStatusException badRequest(String message) {
        return new ResponseStatusException(HttpStatus.BAD_REQUEST, message);
    }

    private static ResponseStatusException conflict(String message) {
        return new ResponseStatusException(HttpStatus.CONFLICT, message);
    }

    private record PreparedSnapshot(long reportVersion, LocalDate fromDate, LocalDate untilDate,
                                    List<ReportFilter> filters, ReportMetrics metrics, String filtersJson,
                                    String metricsJson) {}
}
