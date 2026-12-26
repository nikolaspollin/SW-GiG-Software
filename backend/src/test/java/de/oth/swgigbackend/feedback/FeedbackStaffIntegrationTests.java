package de.oth.swgigbackend.feedback;

import com.jayway.jsonpath.JsonPath;
import de.oth.swgigbackend.feedback.api.FeedbackStaffDtos.FollowUpCreateInput;
import de.oth.swgigbackend.feedback.api.FeedbackStaffDtos.FollowUpEditInput;
import de.oth.swgigbackend.feedback.domain.FeedbackFollowUp.Status;
import de.oth.swgigbackend.feedback.persistence.FeedbackFollowUpRepository;
import de.oth.swgigbackend.feedback.persistence.FeedbackRepository;
import de.oth.swgigbackend.security.StaffUserDetails;
import de.oth.swgigbackend.security.WithManagerSession;
import de.oth.swgigbackend.staff.domain.Role;
import de.oth.swgigbackend.staff.domain.Staff;
import de.oth.swgigbackend.staff.persistence.RoleRepository;
import de.oth.swgigbackend.staff.persistence.StaffRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import tools.jackson.databind.json.JsonMapper;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.hasItems;
import static org.hamcrest.Matchers.not;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.anonymous;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** US36 (F18): managers search feedback and manage follow-ups, service staff see assigned ones. */
@SpringBootTest(properties = "spring.datasource.url=jdbc:h2:mem:feedback-staff-tests;DB_CLOSE_DELAY=-1")
@AutoConfigureMockMvc
@ActiveProfiles({"cart-demo", "demo-accounts"})
@WithManagerSession
class FeedbackStaffIntegrationTests {
    private static final String TABLE_ONE = "demo-table-1";
    private static final String TABLE_TWO = "demo-table-2";
    private static final String MANAGER = "manager@gig.local";
    private static final String SERVICE = "service@gig.local";
    private static final String KITCHEN = "kitchen@gig.local";
    private static final String BAR = "bar@gig.local";
    private static final String E2E_SERVICE = "eve@test.local";
    private static final String INACTIVE_SERVICE = "inactive@test.local";

    @Autowired MockMvc mvc;
    @Autowired JsonMapper json;
    @Autowired FeedbackRepository feedbacks;
    @Autowired FeedbackFollowUpRepository followUps;
    @Autowired StaffRepository accounts;
    @Autowired RoleRepository roles;

    private UUID eveId;
    private UUID inactiveServiceId;

    @BeforeEach
    void setUp() {
        followUps.deleteAll();
        feedbacks.deleteAll();
        deleteTestStaff();

        var serviceRole = roles.findByName(Role.Name.SERVICE).orElseThrow();
        eveId = accounts.save(new Staff("Eve Service", E2E_SERVICE, "test-hash", Set.of(serviceRole))).getId();
        var inactive = new Staff("Inactive Service", INACTIVE_SERVICE, "test-hash", Set.of(serviceRole));
        inactive.setActive(false);
        inactiveServiceId = accounts.save(inactive).getId();
    }

    @AfterEach
    void cleanUp() {
        followUps.deleteAll();
        feedbacks.deleteAll();
        deleteTestStaff();
    }

    @Test
    void managerSearchesFeedbackByTableRatingAndDateAndSortsIt() throws Exception {
        String first = createFeedback(TABLE_ONE, 2, "Slow service");
        String second = createFeedback(TABLE_TWO, 5, "Great food");
        String deleted = createFeedback(TABLE_ONE, 5, "Already gone");
        mvc.perform(delete("/feedback/{id}", deleted).header("Authorization", "Bearer " + TABLE_ONE))
                .andExpect(status().isNoContent());

        mvc.perform(get("/service/feedback").with(staff(MANAGER)))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.content.length()").value(2))
                .andExpect(jsonPath("$.content[0].id").value(second))
                .andExpect(jsonPath("$.content[0].tableName").value("Tisch 2"))
                .andExpect(jsonPath("$.content[0].rating").value(5))
                .andExpect(jsonPath("$.content[0].text").value("Great food"))
                .andExpect(jsonPath("$.content[0].followUps").isEmpty())
                .andExpect(jsonPath("$.content[1].id").value(first))
                .andExpect(jsonPath("$.content[1].tableName").value("Tisch 1"));

        found("?rating=5", second);
        mvc.perform(get("/service/feedback").with(staff(MANAGER)).param("tableName", "tisch 1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].id").value(first));
        mvc.perform(get("/service/feedback").with(staff(MANAGER)).param("tableName", "  tisch 1  "))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].id").value(first));
        found("?tableName=TISCH", second, first);
        found("?sort=rating,asc", first, second);
        found("?sort=rating,desc", second, first);
        found("?sort=createdAt,asc", first, second);

        Instant before = Instant.now().minusSeconds(5);
        Instant after = Instant.now().plusSeconds(5);
        found("?from=" + before + "&until=" + after, second, first);
        found("?until=" + before);
        found("?from=" + after);

        mvc.perform(get("/service/feedback").param("size", "1").param("page", "1").with(staff(MANAGER)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].id").value(first))
                .andExpect(jsonPath("$.page.totalPages").value(2))
                .andExpect(jsonPath("$.page.totalElements").value(2));

        mvc.perform(get("/service/feedback").with(staff(MANAGER)).param("size", "51"))
                .andExpect(status().isBadRequest());
        mvc.perform(get("/service/feedback").with(staff(MANAGER)).param("sort", "text"))
                .andExpect(status().isBadRequest());
        mvc.perform(get("/service/feedback").with(staff(MANAGER)).param("rating", "0"))
                .andExpect(status().isBadRequest());
        mvc.perform(get("/service/feedback").with(staff(MANAGER)).param("rating", "6"))
                .andExpect(status().isBadRequest());
        mvc.perform(get("/service/feedback").with(staff(MANAGER))
                        .param("from", "2026-12-24T00:00:00Z").param("until", "2026-12-23T00:00:00Z"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void managerCreatesEditsAndCancelsFollowUpAndKeepsTheFeedbackReference() throws Exception {
        String feedbackId = createFeedback(TABLE_ONE, 4, "Friendly but slow");
        UUID serviceId = accountId(SERVICE);

        String created = body(postFollowUp(feedbackId, serviceId, "  Ask the kitchen  ", Status.OPEN,
                LocalDate.of(2026, 12, 28))
                .andExpect(status().isCreated())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.version").value(0))
                .andExpect(jsonPath("$.feedbackId").value(feedbackId))
                .andExpect(jsonPath("$.tableName").value("Tisch 1"))
                .andExpect(jsonPath("$.rating").value(4))
                .andExpect(jsonPath("$.feedbackText").value("Friendly but slow"))
                .andExpect(jsonPath("$.assigneeId").value(serviceId.toString()))
                .andExpect(jsonPath("$.assigneeName").value("Demo Service"))
                .andExpect(jsonPath("$.status").value("OPEN"))
                .andExpect(jsonPath("$.note").value("Ask the kitchen"))
                .andExpect(jsonPath("$.dueDate").value("2026-12-28"))
                .andExpect(jsonPath("$.createdBy").value("Demo Manager")));
        String followUpId = JsonPath.read(created, "$.id");
        long version = ((Number) JsonPath.read(created, "$.version")).longValue();

        mvc.perform(get("/service/feedback").with(staff(MANAGER)).param("rating", "4"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].followUps[0].id").value(followUpId))
                .andExpect(jsonPath("$.content[0].followUps[0].note").value("Ask the kitchen"));

        String edited = body(editFollowUp(followUpId, version, eveId, "  Call the guest  ", Status.IN_PROGRESS,
                LocalDate.of(2026, 12, 30))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.version").value(version + 1))
                .andExpect(jsonPath("$.feedbackId").value(feedbackId))
                .andExpect(jsonPath("$.assigneeId").value(eveId.toString()))
                .andExpect(jsonPath("$.assigneeName").value("Eve Service"))
                .andExpect(jsonPath("$.note").value("Call the guest"))
                .andExpect(jsonPath("$.status").value("IN_PROGRESS"))
                .andExpect(jsonPath("$.dueDate").value("2026-12-30"))
                .andExpect(jsonPath("$.createdBy").value("Demo Manager")));
        version = ((Number) JsonPath.read(edited, "$.version")).longValue();

        // Editing a follow-up twice from the same stale state is rejected.
        editFollowUp(followUpId, version - 1, eveId, "Stale edit", Status.DONE, LocalDate.of(2026, 12, 31))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.detail").value(containsString("inzwischen geändert")));

        // Resolved actions still point to their feedback entry.
        String done = body(editFollowUp(followUpId, version, eveId, "Called guest", Status.DONE,
                LocalDate.of(2026, 12, 30))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("DONE")));
        version = ((Number) JsonPath.read(done, "$.version")).longValue();
        mvc.perform(get("/service/feedback").with(staff(MANAGER)).param("rating", "4"))
                .andExpect(jsonPath("$.content[0].followUps[0].status").value("DONE"))
                .andExpect(jsonPath("$.content[0].followUps[0].feedbackId").value(feedbackId));

        mvc.perform(delete("/service/follow-ups/{id}", followUpId).with(staff(MANAGER)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("CANCELLED"))
                .andExpect(jsonPath("$.feedbackId").value(feedbackId))
                .andExpect(jsonPath("$.version").value(version + 1));

        mvc.perform(delete("/service/follow-ups/{id}", followUpId).with(staff(MANAGER)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.detail").value(containsString("bereits storniert")));
        editFollowUp(followUpId, version + 1, eveId, "Too late", Status.DONE, LocalDate.of(2026, 12, 30))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.detail").value(containsString("stornierte Maßnahme")));

        mvc.perform(get("/service/feedback").with(staff(MANAGER)).param("rating", "4"))
                .andExpect(jsonPath("$.content[0].followUps[0].status").value("CANCELLED"))
                .andExpect(jsonPath("$.content[0].followUps[0].feedbackId").value(feedbackId));
        mvc.perform(get("/service/follow-ups").with(staff(MANAGER)).param("status", "CANCELLED"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content.length()").value(1))
                .andExpect(jsonPath("$.content[0].id").value(followUpId))
                .andExpect(jsonPath("$.content[0].feedbackId").value(feedbackId));

        var stored = followUps.findById(UUID.fromString(followUpId)).orElseThrow();
        assertThat(stored.getFeedback().getId().toString()).isEqualTo(feedbackId);
        assertThat(stored.getStatus()).isEqualTo(Status.CANCELLED);
    }

    @Test
    void rejectsInvalidFollowUpInputAndMissingReferences() throws Exception {
        String feedbackId = createFeedback(TABLE_ONE, 3, "Okay");
        UUID serviceId = accountId(SERVICE);
        UUID managerId = accountId(MANAGER);
        UUID kitchenId = accountId(KITCHEN);
        LocalDate due = LocalDate.of(2026, 12, 28);

        // Only active staff with the service role can be assigned.
        for (UUID assignee : List.of(managerId, kitchenId, inactiveServiceId, UUID.randomUUID())) {
            postFollowUp(feedbackId, assignee, "Task", Status.OPEN, due)
                    .andExpect(status().isUnprocessableEntity())
                    .andExpect(jsonPath("$.detail").value("Wähle eine aktive Servicekraft aus."));
        }

        postFollowUp(feedbackId, serviceId, "   ", Status.OPEN, due).andExpect(status().isBadRequest());
        postFollowUp(feedbackId, serviceId, "x".repeat(501), Status.OPEN, due).andExpect(status().isBadRequest());
        postFollowUp(feedbackId, serviceId, "Task", Status.CANCELLED, due)
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.detail").value(containsString("Stornieren")));
        mvc.perform(post("/service/feedback/{id}/follow-ups", feedbackId).with(staff(MANAGER))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"assigneeId\":\"%s\",\"note\":\"Task\",\"status\":\"OPEN\"}".formatted(serviceId)))
                .andExpect(status().isBadRequest());
        mvc.perform(post("/service/feedback/{id}/follow-ups", feedbackId).with(staff(MANAGER))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"assigneeId\":\"%s\",\"note\":\"Task\",\"status\":\"OPEN\",\"dueDate\":\"not-a-date\"}"
                                .formatted(serviceId)))
                .andExpect(status().isBadRequest());
        postFollowUp(UUID.randomUUID().toString(), serviceId, "Task", Status.OPEN, due)
                .andExpect(status().isNotFound());

        // Feedback deleted by the guest is no longer visible or usable.
        String removed = createFeedback(TABLE_TWO, 1, "Sorry");
        mvc.perform(delete("/feedback/{id}", removed).header("Authorization", "Bearer " + TABLE_TWO))
                .andExpect(status().isNoContent());
        postFollowUp(removed, serviceId, "Task", Status.OPEN, due).andExpect(status().isNotFound());

        String created = body(postFollowUp(feedbackId, serviceId, "Task", Status.OPEN, due)
                .andExpect(status().isCreated()));
        String id = JsonPath.read(created, "$.id");
        long version = ((Number) JsonPath.read(created, "$.version")).longValue();

        editFollowUp(id, version, serviceId, " ", Status.OPEN, due).andExpect(status().isBadRequest());
        editFollowUp(id, version, serviceId, "Task", Status.CANCELLED, due)
                .andExpect(status().isUnprocessableEntity());
        editFollowUp(id, version, inactiveServiceId, "Task", Status.OPEN, due)
                .andExpect(status().isUnprocessableEntity());
        editFollowUp(UUID.randomUUID().toString(), version, serviceId, "Task", Status.OPEN, due)
                .andExpect(status().isNotFound());
        mvc.perform(delete("/service/follow-ups/{id}", UUID.randomUUID()).with(staff(MANAGER)))
                .andExpect(status().isNotFound());

        mvc.perform(get("/service/feedback").with(staff(MANAGER)).param("tableName", "x".repeat(121)))
                .andExpect(status().isBadRequest());
        mvc.perform(get("/service/follow-ups").with(staff(MANAGER)).param("status", "UNKNOWN"))
                .andExpect(status().isBadRequest());
        mvc.perform(get("/service/follow-ups").with(staff(MANAGER)).param("size", "0"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void serviceSeesOnlyOwnAssignedFollowUpsWhileManagersSeeAndManageAll() throws Exception {
        String firstFeedback = createFeedback(TABLE_ONE, 5, "Great");
        String secondFeedback = createFeedback(TABLE_TWO, 2, "Slow");
        UUID serviceId = accountId(SERVICE);

        String early = body(postFollowUp(firstFeedback, serviceId, "Early task", Status.OPEN,
                LocalDate.of(2026, 12, 26)).andExpect(status().isCreated()));
        String eveTask = body(postFollowUp(secondFeedback, eveId, "Eve task", Status.OPEN,
                LocalDate.of(2026, 12, 27)).andExpect(status().isCreated()));
        String late = body(postFollowUp(secondFeedback, serviceId, "Late task", Status.OPEN,
                LocalDate.of(2026, 12, 28)).andExpect(status().isCreated()));
        String cancelled = body(postFollowUp(firstFeedback, serviceId, "Cancelled task", Status.IN_PROGRESS,
                LocalDate.of(2026, 12, 29)).andExpect(status().isCreated()));
        String earlyTaskId = JsonPath.read(early, "$.id");
        String eveTaskId = JsonPath.read(eveTask, "$.id");
        String lateTaskId = JsonPath.read(late, "$.id");
        String cancelledTaskId = JsonPath.read(cancelled, "$.id");
        mvc.perform(delete("/service/follow-ups/{id}", cancelledTaskId).with(staff(MANAGER)))
                .andExpect(status().isOk());

        foundFollowUps(SERVICE, "", earlyTaskId, lateTaskId);
        // Assignee and cancelled filters cannot widen what service staff see.
        foundFollowUps(SERVICE, "?assigneeId=" + eveId, earlyTaskId, lateTaskId);
        foundFollowUps(SERVICE, "?status=CANCELLED");
        foundFollowUps(SERVICE, "?status=IN_PROGRESS");
        foundFollowUps(SERVICE, "?status=OPEN", earlyTaskId, lateTaskId);
        foundFollowUps(E2E_SERVICE, "", eveTaskId);

        foundFollowUps(MANAGER, "", earlyTaskId, eveTaskId, lateTaskId, cancelledTaskId);
        foundFollowUps(MANAGER, "?assigneeId=" + serviceId, earlyTaskId, lateTaskId, cancelledTaskId);
        foundFollowUps(MANAGER, "?status=CANCELLED", cancelledTaskId);
        foundFollowUps(MANAGER, "?feedbackId=" + secondFeedback, eveTaskId, lateTaskId);
        mvc.perform(get("/service/follow-ups").with(staff(MANAGER)).param("size", "2").param("page", "1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content.length()").value(2))
                .andExpect(jsonPath("$.content[0].id").value(lateTaskId))
                .andExpect(jsonPath("$.content[1].id").value(cancelledTaskId))
                .andExpect(jsonPath("$.page.totalPages").value(2));
        mvc.perform(get("/service/follow-ups").with(staff(MANAGER)).param("page", "-1"))
                .andExpect(status().isBadRequest());

        mvc.perform(get("/service/follow-ups/assignees").with(staff(MANAGER)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[*].id", hasItems(serviceId.toString(), eveId.toString())))
                .andExpect(jsonPath("$[*].id", not(hasItems(accountId(MANAGER).toString(),
                        accountId(KITCHEN).toString(), inactiveServiceId.toString()))))
                .andExpect(jsonPath("$[0].name").value("Demo Service"))
                .andExpect(jsonPath("$[1].name").value("Eve Service"));

        // Only managers may search feedback, assign, edit or cancel follow-ups.
        mvc.perform(get("/service/feedback").with(staff(SERVICE))).andExpect(status().isForbidden());
        mvc.perform(get("/service/feedback").with(staff(KITCHEN))).andExpect(status().isForbidden());
        mvc.perform(get("/service/feedback").with(anonymous())).andExpect(status().isUnauthorized());
        mvc.perform(get("/service/follow-ups").with(staff(KITCHEN))).andExpect(status().isForbidden());
        mvc.perform(get("/service/follow-ups").with(staff(BAR))).andExpect(status().isForbidden());
        mvc.perform(get("/service/follow-ups").with(anonymous())).andExpect(status().isUnauthorized());
        mvc.perform(get("/service/follow-ups/assignees").with(staff(SERVICE))).andExpect(status().isForbidden());
        mvc.perform(post("/service/feedback/{id}/follow-ups", firstFeedback).with(staff(SERVICE))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(new FollowUpCreateInput(serviceId, "Not allowed", Status.OPEN,
                                LocalDate.of(2026, 12, 30)))))
                .andExpect(status().isForbidden());
        mvc.perform(put("/service/follow-ups/{id}", earlyTaskId).with(staff(SERVICE))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(new FollowUpEditInput(0L, serviceId, "Not allowed",
                                Status.DONE, LocalDate.of(2026, 12, 30)))))
                .andExpect(status().isForbidden());
        mvc.perform(delete("/service/follow-ups/{id}", earlyTaskId).with(staff(SERVICE)))
                .andExpect(status().isForbidden());
    }

    private void found(String query, String... ids) throws Exception {
        var result = body(mvc.perform(get("/service/feedback" + query).with(staff(MANAGER)))
                .andExpect(status().isOk()));
        assertThat(JsonPath.<List<String>>read(result, "$.content[*].id")).containsExactly(ids);
    }

    private void foundFollowUps(String email, String query, String... ids) throws Exception {
        var result = body(mvc.perform(get("/service/follow-ups" + query).with(staff(email)))
                .andExpect(status().isOk()));
        assertThat(JsonPath.<List<String>>read(result, "$.content[*].id")).containsExactly(ids);
    }

    private String createFeedback(String table, int rating, String text) throws Exception {
        var body = mvc.perform(post("/feedback")
                        .header("Authorization", "Bearer " + table)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("rating", rating, "text", text))))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return JsonPath.read(body, "$.id");
    }

    private ResultActions postFollowUp(String feedbackId, UUID assigneeId, String note, Status status,
                                       LocalDate dueDate) throws Exception {
        return mvc.perform(post("/service/feedback/{id}/follow-ups", feedbackId).with(staff(MANAGER))
                .contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(new FollowUpCreateInput(assigneeId, note, status, dueDate))));
    }

    private ResultActions editFollowUp(String id, long version, UUID assigneeId, String note, Status status,
                                       LocalDate dueDate) throws Exception {
        return mvc.perform(put("/service/follow-ups/{id}", id).with(staff(MANAGER))
                .contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(new FollowUpEditInput(version, assigneeId, note, status, dueDate))));
    }

    private UUID accountId(String email) {
        return accounts.findByEmail(email).orElseThrow().getId();
    }

    private RequestPostProcessor staff(String email) {
        return user(new StaffUserDetails(accounts.findByEmail(email).orElseThrow()));
    }

    private void deleteTestStaff() {
        accounts.findAll().stream()
                .filter(member -> member.getEmail().endsWith("@test.local"))
                .forEach(accounts::delete);
    }

    private static String body(ResultActions result) throws Exception {
        return result.andReturn().getResponse().getContentAsString();
    }
}
