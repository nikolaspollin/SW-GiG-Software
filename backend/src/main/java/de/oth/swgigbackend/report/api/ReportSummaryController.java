package de.oth.swgigbackend.report.api;

import de.oth.swgigbackend.report.api.ReportSummaryDtos.ApproveInput;
import de.oth.swgigbackend.report.api.ReportSummaryDtos.EditInput;
import de.oth.swgigbackend.report.api.ReportSummaryDtos.SummaryView;
import de.oth.swgigbackend.report.application.ReportSummaryService;
import de.oth.swgigbackend.report.domain.SummaryStatus;
import de.oth.swgigbackend.security.StaffUserDetails;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Size;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.web.PageableDefault;
import org.springframework.data.web.PagedModel;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.support.ServletUriComponentsBuilder;

import java.util.UUID;

/** Lets managers create, search, edit, approve and delete AI summaries of saved reports (US39). */
@RestController
@PreAuthorize("hasRole('MANAGER')")
public class ReportSummaryController {
    private final ReportSummaryService service;

    public ReportSummaryController(ReportSummaryService service) {
        this.service = service;
    }

    @ModelAttribute
    void disableCaching(HttpServletResponse response) {
        response.setHeader(HttpHeaders.CACHE_CONTROL, "no-store");
    }

    @PostMapping("/reports/{reportId}/summaries")
    public ResponseEntity<SummaryView> generate(@PathVariable UUID reportId,
                                               @AuthenticationPrincipal StaffUserDetails user) {
        var summary = service.generate(reportId, user.getId());
        var location = ServletUriComponentsBuilder.fromCurrentContextPath()
                .path("/report-summaries/{id}").buildAndExpand(summary.id()).toUri();
        return ResponseEntity.created(location).body(summary);
    }

    @GetMapping("/report-summaries")
    public PagedModel<SummaryView> search(
            @RequestParam(required = false) UUID reportId,
            @RequestParam(required = false) SummaryStatus status,
            @RequestParam(defaultValue = "") @Size(max = 120) String query,
            @PageableDefault(size = 20, sort = "createdAt", direction = Sort.Direction.DESC) Pageable pageable) {
        return new PagedModel<>(service.search(reportId, status, query, pageable));
    }

    @GetMapping("/report-summaries/{id}")
    public SummaryView get(@PathVariable UUID id) {
        return service.get(id);
    }

    @PutMapping("/report-summaries/{id}")
    public SummaryView edit(@PathVariable UUID id, @Valid @RequestBody EditInput input) {
        return service.edit(id, input.text(), input.version());
    }

    @PostMapping("/report-summaries/{id}/approve")
    public SummaryView approve(@PathVariable UUID id, @Valid @RequestBody ApproveInput input,
                               @AuthenticationPrincipal StaffUserDetails user) {
        return service.approve(id, input.version(), user.getId());
    }

    @DeleteMapping("/report-summaries/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(@PathVariable UUID id, @RequestParam(required = false) Long version) {
        service.delete(id, version);
    }
}
