package de.oth.swgigbackend.feedback.api;

import de.oth.swgigbackend.feedback.api.FeedbackStaffDtos.AssigneeView;
import de.oth.swgigbackend.feedback.api.FeedbackStaffDtos.FollowUpCreateInput;
import de.oth.swgigbackend.feedback.api.FeedbackStaffDtos.FollowUpEditInput;
import de.oth.swgigbackend.feedback.api.FeedbackStaffDtos.FollowUpView;
import de.oth.swgigbackend.feedback.api.FeedbackStaffDtos.ManagedFeedbackView;
import de.oth.swgigbackend.feedback.application.FeedbackStaffService;
import de.oth.swgigbackend.feedback.domain.FeedbackFollowUp.Status;
import de.oth.swgigbackend.security.StaffUserDetails;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Size;
import org.springframework.data.domain.PageRequest;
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

import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * Lets managers search guest feedback and manage follow-up actions, and lets service staff see
 * the follow-ups assigned to them. Deliberately not below /feedback: those routes are open to guests.
 */
@RestController
@RequestMapping("/service")
public class FeedbackStaffController {
    private final FeedbackStaffService service;

    public FeedbackStaffController(FeedbackStaffService service) {
        this.service = service;
    }

    @ModelAttribute
    void disableCaching(HttpServletResponse response) {
        response.setHeader(HttpHeaders.CACHE_CONTROL, "no-store");
    }

    // from (inclusive) and until (exclusive) refer to when the feedback was written.
    @GetMapping("/feedback")
    @PreAuthorize("hasRole('MANAGER')")
    public PagedModel<ManagedFeedbackView> searchFeedback(
            @RequestParam(required = false) Integer rating,
            @RequestParam(defaultValue = "") @Size(max = 120) String tableName,
            @RequestParam(required = false) Instant from,
            @RequestParam(required = false) Instant until,
            @PageableDefault(size = 20, sort = "createdAt", direction = Sort.Direction.DESC) Pageable pageable) {
        return new PagedModel<>(service.searchFeedback(rating, tableName, from, until, pageable));
    }

    // Service staff only receive their own assigned, not cancelled follow-ups.
    @GetMapping("/follow-ups")
    @PreAuthorize("hasAnyRole('SERVICE', 'MANAGER')")
    public PagedModel<FollowUpView> searchFollowUps(
            @RequestParam(required = false) Set<Status> status,
            @RequestParam(required = false) UUID assigneeId,
            @RequestParam(required = false) UUID feedbackId,
            @RequestParam(defaultValue = "0") @Min(0) int page,
            @RequestParam(defaultValue = "20") @Min(1) @Max(50) int size,
            @AuthenticationPrincipal StaffUserDetails user) {
        var pageable = PageRequest.of(page, size, Sort.by("dueDate").ascending().and(Sort.by("id").ascending()));
        boolean manager = user.getRoles().contains("MANAGER");
        return new PagedModel<>(service.searchFollowUps(status, manager ? assigneeId : null, feedbackId, manager,
                user.getId(), pageable));
    }

    @GetMapping("/follow-ups/assignees")
    @PreAuthorize("hasRole('MANAGER')")
    public List<AssigneeView> assignees() {
        return service.assignees();
    }

    @PostMapping("/feedback/{feedbackId}/follow-ups")
    @PreAuthorize("hasRole('MANAGER')")
    @ResponseStatus(HttpStatus.CREATED)
    public FollowUpView createFollowUp(@PathVariable UUID feedbackId, @Valid @RequestBody FollowUpCreateInput input,
                                       @AuthenticationPrincipal StaffUserDetails user) {
        return service.createFollowUp(feedbackId, input, user.getName());
    }

    @PutMapping("/follow-ups/{id}")
    @PreAuthorize("hasRole('MANAGER')")
    public FollowUpView editFollowUp(@PathVariable UUID id, @Valid @RequestBody FollowUpEditInput input) {
        return service.editFollowUp(id, input);
    }

    @DeleteMapping("/follow-ups/{id}")
    @PreAuthorize("hasRole('MANAGER')")
    public FollowUpView cancelFollowUp(@PathVariable UUID id) {
        return service.cancelFollowUp(id);
    }
}
