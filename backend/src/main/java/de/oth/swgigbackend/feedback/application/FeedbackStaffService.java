package de.oth.swgigbackend.feedback.application;

import de.oth.swgigbackend.feedback.api.FeedbackStaffDtos.AssigneeView;
import de.oth.swgigbackend.feedback.api.FeedbackStaffDtos.FollowUpCreateInput;
import de.oth.swgigbackend.feedback.api.FeedbackStaffDtos.FollowUpEditInput;
import de.oth.swgigbackend.feedback.api.FeedbackStaffDtos.FollowUpView;
import de.oth.swgigbackend.feedback.api.FeedbackStaffDtos.ManagedFeedbackView;
import de.oth.swgigbackend.feedback.domain.Feedback;
import de.oth.swgigbackend.feedback.domain.FeedbackFollowUp;
import de.oth.swgigbackend.feedback.domain.FeedbackFollowUp.Status;
import de.oth.swgigbackend.feedback.persistence.FeedbackFollowUpRepository;
import de.oth.swgigbackend.feedback.persistence.FeedbackRepository;
import de.oth.swgigbackend.staff.domain.Role;
import de.oth.swgigbackend.staff.domain.Staff;
import de.oth.swgigbackend.staff.persistence.StaffRepository;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.time.Instant;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/** Lets managers search guest feedback and manage follow-up actions for it (US36). */
@Service
public class FeedbackStaffService {
    private static final Set<String> SORTABLE = Set.of("createdAt", "rating");
    private static final int MAX_PAGE_SIZE = 50;

    private final FeedbackRepository feedbacks;
    private final FeedbackFollowUpRepository followUps;
    private final StaffRepository staff;

    public FeedbackStaffService(FeedbackRepository feedbacks, FeedbackFollowUpRepository followUps,
                                StaffRepository staff) {
        this.feedbacks = feedbacks;
        this.followUps = followUps;
        this.staff = staff;
    }

    @Transactional(readOnly = true)
    public Page<ManagedFeedbackView> searchFeedback(Integer rating, String tableName, Instant from, Instant until,
                                                    Pageable pageable) {
        if (pageable.getPageSize() > MAX_PAGE_SIZE) {
            throw badRequest("Pro Seite sind höchstens 50 Feedback-Einträge erlaubt.");
        }
        if (rating != null && (rating < 1 || rating > 5)) {
            throw badRequest("Die Bewertung muss zwischen 1 und 5 liegen.");
        }
        if (from != null && until != null && !from.isBefore(until)) {
            throw badRequest("Bitte den Zeitraum prüfen.");
        }
        var search = tableName == null ? "" : tableName.strip();
        if (search.length() > 120) {
            throw badRequest("Der Tischname darf höchstens 120 Zeichen lang sein.");
        }
        var sorted = sorted(pageable.getSort());
        var pageableWithTieBreaker = PageRequest.of(pageable.getPageNumber(), pageable.getPageSize(), sorted);
        var page = feedbacks.search(rating, search, from, until, pageableWithTieBreaker);
        var ids = page.getContent().stream().map(Feedback::getId).toList();
        var byFeedback = ids.isEmpty()
                ? Map.<UUID, List<FollowUpView>>of()
                : followUps.findByFeedbackIdInOrderByDueDateAscIdAsc(ids).stream()
                        .collect(Collectors.groupingBy(followUp -> followUp.getFeedback().getId(),
                                Collectors.mapping(FollowUpView::from, Collectors.toList())));
        return page.map(feedback -> ManagedFeedbackView.from(feedback,
                byFeedback.getOrDefault(feedback.getId(), List.of())));
    }

    @Transactional(readOnly = true)
    public Page<FollowUpView> searchFollowUps(Set<Status> requestedStatuses, UUID assigneeId, UUID feedbackId,
                                              boolean manager, UUID currentStaffId, Pageable pageable) {
        var statuses = requestedStatuses == null || requestedStatuses.isEmpty()
                ? EnumSet.allOf(Status.class)
                : EnumSet.copyOf(requestedStatuses);
        if (!manager) {
            // Service staff only see their own open work, never follow-ups of other people or cancelled ones.
            assigneeId = currentStaffId;
            statuses.remove(Status.CANCELLED);
            if (statuses.isEmpty()) {
                return new PageImpl<>(List.of(), pageable, 0);
            }
        }
        return followUps.search(statuses, assigneeId, feedbackId, pageable).map(FollowUpView::from);
    }

    @Transactional(readOnly = true)
    public List<AssigneeView> assignees() {
        return staff.findActiveWithRole(Role.Name.SERVICE).stream()
                .map(member -> new AssigneeView(member.getId(), member.getName()))
                .toList();
    }

    @Transactional
    public FollowUpView createFollowUp(UUID feedbackId, FollowUpCreateInput input, String createdBy) {
        var feedback = feedbacks.findByIdAndDeletedFalse(feedbackId).orElseThrow(() ->
                new ResponseStatusException(HttpStatus.NOT_FOUND, "Das Feedback wurde nicht gefunden."));
        var followUp = new FeedbackFollowUp(feedback, requireAssignee(input.assigneeId()), input.note().strip(),
                requireOpenStatus(input.status()), input.dueDate(), createdBy);
        return FollowUpView.from(followUps.saveAndFlush(followUp));
    }

    @Transactional
    public FollowUpView editFollowUp(UUID id, FollowUpEditInput input) {
        var followUp = requireFollowUp(id);
        if (followUp.getStatus() == Status.CANCELLED) {
            throw conflict("Eine stornierte Maßnahme kann nicht mehr bearbeitet werden.");
        }
        if (followUp.getVersion() != input.version()) {
            throw conflict("Die Maßnahme wurde inzwischen geändert. Bitte aktualisieren und erneut bearbeiten.");
        }
        followUp.edit(requireAssignee(input.assigneeId()), input.note().strip(), requireOpenStatus(input.status()),
                input.dueDate());
        return FollowUpView.from(followUps.saveAndFlush(followUp));
    }

    // Cancelling keeps the row so already resolved or started actions stay traceable.
    @Transactional
    public FollowUpView cancelFollowUp(UUID id) {
        var followUp = requireFollowUp(id);
        if (followUp.getStatus() == Status.CANCELLED) {
            throw conflict("Die Maßnahme ist bereits storniert.");
        }
        followUp.cancel();
        return FollowUpView.from(followUps.saveAndFlush(followUp));
    }

    private FeedbackFollowUp requireFollowUp(UUID id) {
        return followUps.findById(id).orElseThrow(() ->
                new ResponseStatusException(HttpStatus.NOT_FOUND, "Die Maßnahme wurde nicht gefunden."));
    }

    private Staff requireAssignee(UUID assigneeId) {
        return staff.findById(assigneeId)
                .filter(Staff::isActive)
                .filter(member -> member.getRoles().stream()
                        .anyMatch(role -> role.getName() == Role.Name.SERVICE))
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.UNPROCESSABLE_ENTITY,
                        "Wähle eine aktive Servicekraft aus."));
    }

    private static Status requireOpenStatus(Status status) {
        if (status == Status.CANCELLED) {
            throw new ResponseStatusException(HttpStatus.UNPROCESSABLE_ENTITY,
                    "Eine Maßnahme wird über „Stornieren“ beendet.");
        }
        return status;
    }

    private static Sort sorted(Sort sort) {
        if (sort.isUnsorted()) {
            return Sort.by(Sort.Order.desc("createdAt"), Sort.Order.asc("id"));
        }
        var result = Sort.unsorted();
        for (var order : sort) {
            if (!SORTABLE.contains(order.getProperty())) {
                throw badRequest("Feedback lässt sich nach createdAt oder rating sortieren.");
            }
            result = result.and(Sort.by(order));
        }
        // Newest first makes equal ratings or timestamps deterministic.
        return result.and(Sort.by(Sort.Order.desc("createdAt"), Sort.Order.asc("id")));
    }

    private static ResponseStatusException badRequest(String message) {
        return new ResponseStatusException(HttpStatus.BAD_REQUEST, message);
    }

    private static ResponseStatusException conflict(String message) {
        return new ResponseStatusException(HttpStatus.CONFLICT, message);
    }
}
