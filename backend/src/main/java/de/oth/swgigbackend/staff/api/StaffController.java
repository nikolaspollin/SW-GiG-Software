package de.oth.swgigbackend.staff.api;

import de.oth.swgigbackend.staff.application.StaffOnboardingService;
import de.oth.swgigbackend.staff.application.StaffService;
import de.oth.swgigbackend.staff.domain.Role;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Size;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.data.web.PagedModel;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

/** REST API for managers to maintain staff accounts and their role assignments. */
@RestController
@RequestMapping("/staff")
@PreAuthorize("hasRole('MANAGER')")
public class StaffController {
    private final StaffService staffService;
    private final StaffOnboardingService onboardingService;

    public StaffController(StaffService staffService, StaffOnboardingService onboardingService) {
        this.staffService = staffService;
        this.onboardingService = onboardingService;
    }

    @GetMapping
    public PagedModel<StaffResponse> search(
            @RequestParam(defaultValue = "") @Size(max = 120) String name,
            @RequestParam(required = false) Role.Name role,
            @RequestParam(required = false) Boolean active,
            @RequestParam(defaultValue = "0") @Min(0) int page,
            @RequestParam(defaultValue = "20") @Min(1) @Max(50) int size) {
        // The id makes the order stable when two people have the same name.
        var sort = Sort.by(Sort.Order.asc("name").ignoreCase(), Sort.Order.asc("id"));
        return new PagedModel<>(staffService.search(name, role, active, PageRequest.of(page, size, sort)));
    }

    @GetMapping("/{staffId}")
    public StaffResponse getStaff(@PathVariable UUID staffId) {
        return staffService.getStaff(staffId);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public StaffResponse createStaff(@Valid @RequestBody StaffCreateRequest request) {
        return onboardingService.createAndInvite(request);
    }

    // Replaces the previous link, for example when the email got lost or the link has expired.
    @PostMapping("/{staffId}/invitation")
    public StaffResponse inviteAgain(@PathVariable UUID staffId) {
        return onboardingService.inviteAgain(staffId);
    }

    @PutMapping("/{staffId}")
    public StaffResponse updateStaff(@PathVariable UUID staffId, @Valid @RequestBody StaffUpdateRequest request) {
        return staffService.updateStaff(staffId, request);
    }

    @DeleteMapping("/{staffId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void deactivateStaff(@PathVariable UUID staffId) {
        staffService.deactivateStaff(staffId);
    }
}
