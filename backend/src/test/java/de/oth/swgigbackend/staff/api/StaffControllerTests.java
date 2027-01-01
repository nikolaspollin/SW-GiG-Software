package de.oth.swgigbackend.staff.api;

import de.oth.swgigbackend.security.WithManagerSession;
import de.oth.swgigbackend.staff.domain.Role;
import de.oth.swgigbackend.staff.persistence.StaffInvitationRepository;
import de.oth.swgigbackend.staff.persistence.StaffRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import tools.jackson.databind.json.JsonMapper;

import java.time.Instant;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

// HTTP integration tests for /staff: validation, duplicates, search with paging and the last-manager rule.
// An own in-memory database keeps the seeded demo accounts separate from other test classes.
// The demo-accounts profile provides the demo manager that the last-manager tests rely on.
@SpringBootTest(properties = "spring.datasource.url=jdbc:h2:mem:staff-tests;DB_CLOSE_DELAY=-1")
@AutoConfigureMockMvc
@ActiveProfiles("demo-accounts")
@WithManagerSession
class StaffControllerTests {
    @Autowired MockMvc mvc;
    @Autowired JsonMapper json;
    @Autowired StaffRepository staff;
    @Autowired StaffInvitationRepository invitations;

    @AfterEach
    void cleanUp() {
        invitations.deleteAll();
        staff.findAll().stream()
                .filter(member -> member.getEmail().endsWith("@test.local"))
                .forEach(staff::delete);
    }

    @Test
    void rejectsStaffWithoutManagerRole() throws Exception {
        mvc.perform(get("/staff").with(user("service@test.local").roles("SERVICE")))
                .andExpect(status().isForbidden());
    }

    @Test
    void createsStaffWithNormalizedEmailAndOpenInvitation() throws Exception {
        create(new StaffCreateRequest("Anna Service", "Anna@Test.Local", true,
                Set.of(Role.Name.SERVICE, Role.Name.BAR), null))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.id").isNotEmpty())
                .andExpect(jsonPath("$.email").value("anna@test.local"))
                .andExpect(jsonPath("$.procurementContact").value(false))
                .andExpect(jsonPath("$.roles[0]").value("SERVICE"))
                .andExpect(jsonPath("$.roles[1]").value("BAR"))
                // The tests have no email account, so the invitation exists but was not sent.
                .andExpect(jsonPath("$.invitation").value("NOT_SENT"))
                .andExpect(jsonPath("$.passwordHash").doesNotExist());

        assertThat(staff.findByEmail("anna@test.local")).isPresent();
    }

    @Test
    void rejectsDuplicateEmailIgnoringCase() throws Exception {
        create(request("Anna", "anna@test.local", Role.Name.SERVICE)).andExpect(status().isCreated());

        create(request("Anna Zwei", "ANNA@test.local", Role.Name.KITCHEN))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.detail").value(containsString("E-Mail")));
    }

    @Test
    void rejectsUnknownRoleAndMissingRoles() throws Exception {
        mvc.perform(post("/staff").contentType(MediaType.APPLICATION_JSON).content("""
                        {"name":"X","email":"x@test.local",
                         "active":true,"roles":["CHEF"]}"""))
                .andExpect(status().isBadRequest());

        create(new StaffCreateRequest("X", "x@test.local", true, Set.of(), null))
                .andExpect(status().isBadRequest());
    }

    @Test
    void rejectsInvalidEmail() throws Exception {
        create(new StaffCreateRequest("X", "not-an-email", true, Set.of(Role.Name.BAR), null))
                .andExpect(status().isBadRequest());
    }

    @Test
    void updatesStaffDetails() throws Exception {
        var id = createdId(request("Ben", "ben@test.local", Role.Name.SERVICE));
        var update = new StaffUpdateRequest(0L, "Ben Bar", "ben.bar@test.local", true, Set.of(Role.Name.BAR), true);

        mvc.perform(put("/staff/{id}", id).contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(update)))
                .andExpect(status().isOk());

        mvc.perform(get("/staff/{id}", id))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("Ben Bar"))
                .andExpect(jsonPath("$.email").value("ben.bar@test.local"))
                .andExpect(jsonPath("$.procurementContact").value(true))
                .andExpect(jsonPath("$.roles.length()").value(1))
                .andExpect(jsonPath("$.roles[0]").value("BAR"));
    }

    @Test
    void rejectsUpdateToEmailOfAnotherPerson() throws Exception {
        createdId(request("Anna", "anna@test.local", Role.Name.SERVICE));
        var id = createdId(request("Ben", "ben@test.local", Role.Name.SERVICE));
        var update = new StaffUpdateRequest(0L, "Ben", "anna@test.local", true, Set.of(Role.Name.SERVICE), null);

        mvc.perform(put("/staff/{id}", id).contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(update)))
                .andExpect(status().isConflict());
    }

    @Test
    void rejectsEditsWithAnOutdatedOrMissingVersion() throws Exception {
        var id = createdId(request("Ben", "ben@test.local", Role.Name.SERVICE));
        var version = versionOf(id);

        update(id, new StaffUpdateRequest(version, "Ben Neu", "ben@test.local", true, Set.of(Role.Name.SERVICE), null))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.version").value(version + 1));
        update(id, new StaffUpdateRequest(version, "Ben Alt", "ben@test.local", true, Set.of(Role.Name.SERVICE), null))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.detail").value(containsString("Bitte neu laden")));
        update(id, new StaffUpdateRequest(null, "Ben Alt", "ben@test.local", true, Set.of(Role.Name.SERVICE), null))
                .andExpect(status().isBadRequest());

        mvc.perform(get("/staff/{id}", id)).andExpect(jsonPath("$.name").value("Ben Neu"));
    }

    @Test
    void deactivatesInsteadOfDeleting() throws Exception {
        var id = createdId(request("Carla", "carla@test.local", Role.Name.KITCHEN));

        mvc.perform(delete("/staff/{id}", id)).andExpect(status().isNoContent());

        mvc.perform(get("/staff/{id}", id))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.active").value(false));
    }

    @Test
    void protectsTheLastActiveManager() throws Exception {
        // The seeded demo manager is the only active manager in this database.
        var demoManager = staff.findByEmail("manager@gig.local").orElseThrow().getId();

        mvc.perform(delete("/staff/{id}", demoManager))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.detail").value(containsString("Leitung")));

        var withoutManagerRole = new StaffUpdateRequest(versionOf(demoManager), "Demo Manager", "manager@gig.local",
                true, Set.of(Role.Name.SERVICE), null);
        mvc.perform(put("/staff/{id}", demoManager).contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(withoutManagerRole)))
                .andExpect(status().isConflict());

        // An invited manager without a password cannot sign in yet and therefore does not count.
        createdId(request("Second Boss", "boss@test.local", Role.Name.MANAGER));
        mvc.perform(delete("/staff/{id}", demoManager)).andExpect(status().isConflict());

        // Once the second manager accepted the invitation, the first one may step down.
        var invitation = invitations.findAll().getFirst();
        invitation.accept(Instant.now());
        invitations.save(invitation);
        mvc.perform(delete("/staff/{id}", demoManager)).andExpect(status().isNoContent());
        reactivate(demoManager);
    }

    @Test
    void searchesByNameRoleAndActiveSortedByName() throws Exception {
        createdId(request("zora Cook", "zora@test.local", Role.Name.KITCHEN));
        createdId(request("Adam Cook", "adam@test.local", Role.Name.KITCHEN, Role.Name.SERVICE));
        var inactive = createdId(request("Mia Cook", "mia@test.local", Role.Name.KITCHEN));
        createdId(request("Paul Bar", "paul@test.local", Role.Name.BAR));
        mvc.perform(delete("/staff/{id}", inactive)).andExpect(status().isNoContent());

        mvc.perform(get("/staff").param("name", "cook").param("role", "KITCHEN").param("active", "true"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content.length()").value(2))
                .andExpect(jsonPath("$.content[0].name").value("Adam Cook"))
                .andExpect(jsonPath("$.content[1].name").value("zora Cook"))
                .andExpect(jsonPath("$.page.totalElements").value(2));

        mvc.perform(get("/staff").param("name", "cook").param("size", "1").param("page", "1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content.length()").value(1))
                .andExpect(jsonPath("$.content[0].name").value("Mia Cook"))
                .andExpect(jsonPath("$.page.totalPages").value(3));
    }

    @Test
    void treatsSearchWildcardsAsText() throws Exception {
        createdId(request("100% Service", "percent@test.local", Role.Name.SERVICE));
        createdId(request("1000 Service", "plain@test.local", Role.Name.SERVICE));

        mvc.perform(get("/staff").param("name", "100%"))
                .andExpect(jsonPath("$.content.length()").value(1))
                .andExpect(jsonPath("$.content[0].email").value("percent@test.local"));
    }

    @Test
    void answers404ForUnknownStaff() throws Exception {
        mvc.perform(get("/staff/{id}", UUID.randomUUID())).andExpect(status().isNotFound());
        mvc.perform(delete("/staff/{id}", UUID.randomUUID())).andExpect(status().isNotFound());
    }

    private static StaffCreateRequest request(String name, String email, Role.Name... roles) {
        return new StaffCreateRequest(name, email, true, Set.of(roles), null);
    }

    private ResultActions create(StaffCreateRequest request) throws Exception {
        return mvc.perform(post("/staff").contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(request)));
    }

    private ResultActions update(UUID id, StaffUpdateRequest request) throws Exception {
        return mvc.perform(put("/staff/{id}", id).contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(request)));
    }

    private long versionOf(UUID id) {
        return staff.findById(id).orElseThrow().getVersion();
    }

    private UUID createdId(StaffCreateRequest request) throws Exception {
        var body = create(request).andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        return json.readValue(body, StaffResponse.class).id();
    }

    private void reactivate(UUID id) {
        var member = staff.findById(id).orElseThrow();
        member.setActive(true);
        staff.save(member);
    }
}
