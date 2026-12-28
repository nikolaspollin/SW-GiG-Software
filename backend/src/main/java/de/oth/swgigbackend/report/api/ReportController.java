package de.oth.swgigbackend.report.api;

import de.oth.swgigbackend.report.api.ReportDtos.CreateInput;
import de.oth.swgigbackend.report.api.ReportDtos.EditInput;
import de.oth.swgigbackend.report.api.ReportDtos.ReportDetail;
import de.oth.swgigbackend.report.api.ReportDtos.ReportSummary;
import de.oth.swgigbackend.report.api.ReportDtos.SendInput;
import de.oth.swgigbackend.report.application.ReportNotificationService;
import de.oth.swgigbackend.report.application.ReportService;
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
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

/** Lets managers manage saved operational reports, read their KPIs and send them by email (US33, US34). */
@RestController
@RequestMapping("/reports")
@PreAuthorize("hasRole('MANAGER')")
public class ReportController {
    private final ReportService service;
    private final ReportNotificationService notifications;

    public ReportController(ReportService service, ReportNotificationService notifications) {
        this.service = service;
        this.notifications = notifications;
    }

    @ModelAttribute
    void disableCaching(HttpServletResponse response) {
        response.setHeader(HttpHeaders.CACHE_CONTROL, "no-store");
    }

    @GetMapping
    public PagedModel<ReportSummary> search(
            @RequestParam(defaultValue = "") @Size(max = 120) String name,
            @PageableDefault(size = 20, sort = "createdAt", direction = Sort.Direction.DESC) Pageable pageable) {
        return new PagedModel<>(service.search(name, pageable));
    }

    @GetMapping("/{id}")
    public ReportDetail get(@PathVariable UUID id) {
        return service.get(id);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public ReportSummary create(@Valid @RequestBody CreateInput input,
                                @AuthenticationPrincipal StaffUserDetails user) {
        return service.create(input, user.getId());
    }

    @PutMapping("/{id}")
    public ReportSummary edit(@PathVariable UUID id, @Valid @RequestBody EditInput input) {
        return service.edit(id, input);
    }

    @PostMapping("/{id}/send")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void send(@PathVariable UUID id, @Valid @RequestBody SendInput input) {
        notifications.send(id, input.recipient().strip(), input.version());
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(@PathVariable UUID id) {
        service.delete(id);
    }
}
