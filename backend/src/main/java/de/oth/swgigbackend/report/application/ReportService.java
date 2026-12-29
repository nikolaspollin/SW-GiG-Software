package de.oth.swgigbackend.report.application;

import de.oth.swgigbackend.order.OrderSource;
import de.oth.swgigbackend.report.api.ReportDtos.CreateInput;
import de.oth.swgigbackend.report.api.ReportDtos.EditInput;
import de.oth.swgigbackend.report.api.ReportDtos.FilterInput;
import de.oth.swgigbackend.report.api.ReportDtos.ReportDetail;
import de.oth.swgigbackend.report.api.ReportDtos.ReportSummary;
import de.oth.swgigbackend.report.domain.ReportFilter;
import de.oth.swgigbackend.report.domain.ReportFilter.Field;
import de.oth.swgigbackend.report.domain.SavedReport;
import de.oth.swgigbackend.report.persistence.ReportAiSummaryRepository;
import de.oth.swgigbackend.report.persistence.SavedReportRepository;
import de.oth.swgigbackend.staff.persistence.StaffRepository;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/** Lets managers create, search, edit and delete saved operational reports (US33). */
@Service
public class ReportService {
    private static final Set<String> SORTABLE = Set.of("name", "createdAt", "fromDate");
    private static final int MAX_PAGE_SIZE = 50;

    private final SavedReportRepository reports;
    private final ReportAiSummaryRepository summaries;
    private final StaffRepository staff;
    private final ReportMetricsService metrics;

    public ReportService(SavedReportRepository reports, ReportAiSummaryRepository summaries, StaffRepository staff,
                         ReportMetricsService metrics) {
        this.reports = reports;
        this.summaries = summaries;
        this.staff = staff;
        this.metrics = metrics;
    }

    @Transactional(readOnly = true)
    public Page<ReportSummary> search(String name, Pageable pageable) {
        if (pageable.getPageSize() > MAX_PAGE_SIZE) {
            throw badRequest("Pro Seite sind höchstens 50 Auswertungen erlaubt.");
        }
        var search = name == null ? "" : name.strip();
        if (search.length() > 120) {
            throw badRequest("Der Suchbegriff darf höchstens 120 Zeichen lang sein.");
        }
        var page = reports.search(search, withTieBreakers(pageable));
        return page.map(ReportSummary::from);
    }

    @Transactional(readOnly = true)
    public ReportDetail get(UUID id) {
        var report = requireReport(id);
        return new ReportDetail(ReportSummary.from(report), metrics.calculate(report));
    }

    @Transactional
    public ReportSummary create(CreateInput input, UUID ownerId) {
        var owner = staff.findById(ownerId).orElseThrow(() ->
                new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Bitte melde dich erneut an."));
        requireRange(input.fromDate(), input.untilDate());
        var report = new SavedReport(input.name().strip(), input.fromDate(), input.untilDate(), owner,
                filters(input.filters()));
        return ReportSummary.from(reports.saveAndFlush(report));
    }

    @Transactional
    public ReportSummary edit(UUID id, EditInput input) {
        var report = requireReport(id);
        if (report.getVersion() != input.version()) {
            throw conflict("Die Auswertung wurde inzwischen geändert. Bitte aktualisieren und erneut bearbeiten.");
        }
        requireRange(input.fromDate(), input.untilDate());
        report.edit(input.name().strip(), input.fromDate(), input.untilDate(), filters(input.filters()));
        return ReportSummary.from(reports.saveAndFlush(report));
    }

    @Transactional
    public void delete(UUID id) {
        var report = requireReport(id);
        // Saved summaries point to this report and would block its deletion.
        var existingSummaries = summaries.findAllByReportId(id);
        summaries.deleteAll(existingSummaries);
        summaries.flush();
        reports.delete(report);
        reports.flush();
    }

    private SavedReport requireReport(UUID id) {
        return reports.findById(id).orElseThrow(() ->
                new ResponseStatusException(HttpStatus.NOT_FOUND, "Die Auswertung wurde nicht gefunden."));
    }

    private static void requireRange(LocalDate fromDate, LocalDate untilDate) {
        if (fromDate.isAfter(untilDate)) {
            throw badRequest("Das Startdatum darf nicht nach dem Enddatum liegen.");
        }
    }

    private static List<ReportFilter> filters(List<FilterInput> inputs) {
        if (inputs == null) {
            return List.of();
        }
        var seen = EnumSet.noneOf(Field.class);
        var filters = new ArrayList<ReportFilter>();
        for (var input : inputs) {
            if (!seen.add(input.field())) {
                throw badRequest("Jeder Filter darf nur einmal vorkommen.");
            }
            var value = input.value().strip();
            if (input.field() == Field.SOURCE && !isSource(value)) {
                throw badRequest("Als Quelle ist nur QR oder SERVICE erlaubt.");
            }
            filters.add(new ReportFilter(input.field(), value));
        }
        return filters;
    }

    private static boolean isSource(String value) {
        try {
            OrderSource.valueOf(value);
            return true;
        } catch (IllegalArgumentException exception) {
            return false;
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
                throw badRequest("Auswertungen lassen sich nach name, createdAt oder fromDate sortieren.");
            }
            sorted = sorted.and(Sort.by(order));
        }
        // Newest first makes equal names or dates deterministic.
        return PageRequest.of(pageable.getPageNumber(), pageable.getPageSize(),
                sorted.and(Sort.by(Sort.Order.desc("createdAt"), Sort.Order.asc("id"))));
    }

    private static ResponseStatusException badRequest(String message) {
        return new ResponseStatusException(HttpStatus.BAD_REQUEST, message);
    }

    private static ResponseStatusException conflict(String message) {
        return new ResponseStatusException(HttpStatus.CONFLICT, message);
    }
}
