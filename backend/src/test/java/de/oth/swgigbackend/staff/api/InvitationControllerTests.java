package de.oth.swgigbackend.staff.api;

import de.oth.swgigbackend.email.EmailClient;
import de.oth.swgigbackend.security.WithManagerSession;
import de.oth.swgigbackend.staff.application.InvalidInvitationException;
import de.oth.swgigbackend.staff.application.StaffInvitationService;
import de.oth.swgigbackend.staff.domain.Role;
import de.oth.swgigbackend.staff.persistence.StaffInvitationRepository;
import de.oth.swgigbackend.staff.persistence.StaffRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.web.client.ResourceAccessException;
import tools.jackson.databind.json.JsonMapper;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.nullValue;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.anonymous;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

// Follows an invitation over HTTP: a manager creates the account, the invited person uses the link from the email.
@SpringBootTest(properties = "spring.datasource.url=jdbc:h2:mem:invitation-tests;DB_CLOSE_DELAY=-1")
@AutoConfigureMockMvc
@WithManagerSession
@ExtendWith(OutputCaptureExtension.class)
class InvitationControllerTests {
    @Autowired MockMvc mvc;
    @Autowired JsonMapper json;
    @Autowired StaffRepository staff;
    @Autowired StaffInvitationRepository invitations;
    @Autowired StaffInvitationService invitationService;
    @Autowired JdbcTemplate jdbc;
    @MockitoSpyBean PasswordEncoder passwordEncoder;
    @MockitoBean EmailClient emailClient;

    private record Email(String recipient, String text) {}

    private final List<Email> sent = new ArrayList<>();

    @BeforeEach
    void collectEmails() {
        doAnswer(call -> sent.add(new Email(call.getArgument(0), call.getArgument(2))))
                .when(emailClient).send(anyString(), anyString(), anyString());
    }

    @AfterEach
    void cleanUp() {
        invitations.deleteAll();
        staff.deleteAll();
    }

    @Test
    void invitedPersonChoosesAPasswordAndSignsIn() throws Exception {
        var id = invite("Anna Service", "anna@test.local", true);

        assertThat(sent.getFirst().recipient()).isEqualTo("anna@test.local");
        expectInvitation(id, "SENT");
        signIn("anna@test.local", "my-own-password").andExpect(status().isUnauthorized());

        lookup(lastToken())
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("Anna Service"))
                .andExpect(jsonPath("$.email").value("anna@test.local"));
        accept(lastToken(), "my-own-password").andExpect(status().isNoContent());

        signIn("anna@test.local", "my-own-password").andExpect(status().isNoContent());
        mvc.perform(get("/staff/{id}", id)).andExpect(jsonPath("$.invitation").value(nullValue()));
    }

    @Test
    void linkWorksOnlyOnce() throws Exception {
        invite("Anna", "anna@test.local", true);
        accept(lastToken(), "my-own-password").andExpect(status().isNoContent());

        lookup(lastToken()).andExpect(status().isNotFound());
        accept(lastToken(), "stolen-password")
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.detail").value(containsString("ungültig oder abgelaufen")));
        signIn("anna@test.local", "my-own-password").andExpect(status().isNoContent());
    }

    @Test
    void twoSimultaneousUsesOfOneLinkSetOnlyOnePassword() throws Exception {
        invite("Anna", "anna@test.local", true);
        var token = lastToken();
        var start = new CountDownLatch(1);
        try (var executor = Executors.newFixedThreadPool(2)) {
            var results = List.of("first-password", "second-password").stream().map(password -> executor.submit(() -> {
                start.await();
                try {
                    invitationService.accept(token, password);
                    return true;
                } catch (InvalidInvitationException exception) {
                    return false;
                }
            })).toList();
            start.countDown();
            assertThat(List.of(results.get(0).get(), results.get(1).get())).containsExactlyInAnyOrder(true, false);
        }
    }

    @Test
    void expiredLinkFailsUntilTheManagerInvitesAgain() throws Exception {
        var id = invite("Anna", "anna@test.local", true);
        var expired = lastToken();
        jdbc.update("update staff_invitations set expires_at = ?", Timestamp.from(Instant.now().minusSeconds(1)));

        lookup(expired).andExpect(status().isNotFound());
        accept(expired, "my-own-password").andExpect(status().isNotFound());
        expectInvitation(id, "EXPIRED");

        inviteAgain(id).andExpect(status().isOk()).andExpect(jsonPath("$.invitation").value("SENT"));
        accept(expired, "my-own-password").andExpect(status().isNotFound());
        accept(lastToken(), "my-own-password").andExpect(status().isNoContent());
    }

    @Test
    void keepsTheAccountWhenTheEmailCannotBeSent() throws Exception {
        doThrow(new ResourceAccessException("down")).when(emailClient).send(anyString(), anyString(), anyString());
        var id = invite("Anna", "anna@test.local", true);
        expectInvitation(id, "NOT_SENT");

        collectEmails();
        inviteAgain(id).andExpect(status().isOk()).andExpect(jsonPath("$.invitation").value("SENT"));
        accept(lastToken(), "my-own-password").andExpect(status().isNoContent());
    }

    @Test
    void writesTheLinkToTheLogWhenNoEmailAccountIsConfigured(CapturedOutput output) throws Exception {
        var unconfigured = new EmailClient("http://127.0.0.1", "", "");
        doAnswer(call -> {
            unconfigured.send(call.getArgument(0), call.getArgument(1), call.getArgument(2));
            return null;
        }).when(emailClient).send(anyString(), anyString(), anyString());

        var id = invite("Anna", "anna@test.local", true);

        expectInvitation(id, "NOT_SENT");
        accept(tokenIn(output.getOut()), "my-own-password").andExpect(status().isNoContent());
        signIn("anna@test.local", "my-own-password").andExpect(status().isNoContent());
    }

    @Test
    void correctedEmailInvalidatesTheOldLink() throws Exception {
        var id = invite("Anna", "wrong@test.local", true);

        mvc.perform(put("/staff/{id}", id).contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(
                        new StaffUpdateRequest(0L, "Anna", "anna@test.local", true, Set.of(Role.Name.SERVICE), null))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.invitation").value("NOT_SENT"));

        accept(lastToken(), "my-own-password").andExpect(status().isNotFound());
        inviteAgain(id).andExpect(status().isOk());
        assertThat(sent.getLast().recipient()).isEqualTo("anna@test.local");
    }

    @Test
    void inactivePeopleAreNeitherInvitedNorAbleToAccept() throws Exception {
        var inactive = invite("Ben", "ben@test.local", false);
        assertThat(sent).isEmpty();
        inviteAgain(inactive).andExpect(status().isConflict())
                .andExpect(jsonPath("$.detail").value(containsString("deaktiviert")));

        var active = invite("Anna", "anna@test.local", true);
        mvc.perform(delete("/staff/{id}", active)).andExpect(status().isNoContent());
        accept(lastToken(), "my-own-password").andExpect(status().isNotFound());
    }

    @Test
    void acceptingDoesNotUndoADeactivationAtTheSameMoment() throws Exception {
        var id = invite("Anna", "anna@test.local", true);
        // The other transaction commits while the chosen password is being hashed.
        doAnswer(call -> {
            // Another thread, because this one would join the transaction under test.
            CompletableFuture.runAsync(() -> jdbc.update(
                    "update staff set active = false, version = version + 1 where id = ?", id)).join();
            return call.callRealMethod();
        }).when(passwordEncoder).encode("my-own-password");

        accept(lastToken(), "my-own-password")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.detail").value(containsString("noch einmal")));

        assertThat(staff.findById(id).orElseThrow().isActive()).isFalse();
    }

    @Test
    void doesNotInvitePeopleWhoAlreadyHaveAPassword() throws Exception {
        var id = invite("Anna", "anna@test.local", true);
        accept(lastToken(), "my-own-password").andExpect(status().isNoContent());

        inviteAgain(id).andExpect(status().isConflict());
        inviteAgain(UUID.randomUUID()).andExpect(status().isNotFound());
        assertThat(sent).hasSize(1);
    }

    @Test
    void rejectsUnsuitablePasswordsAndKeepsTheLinkUsable() throws Exception {
        invite("Anna", "anna@test.local", true);

        accept(lastToken(), "short").andExpect(status().isBadRequest());
        // 40 characters, but 80 bytes: each umlaut takes two bytes in UTF-8.
        accept(lastToken(), "ä".repeat(40))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value("Das Passwort ist zu lang."));
        accept(lastToken(), "a".repeat(72)).andExpect(status().isNoContent());
    }

    @Test
    void onlyManagersInviteAndUnknownTokensFail() throws Exception {
        var id = invite("Anna", "anna@test.local", true);

        mvc.perform(post("/staff/{id}/invitation", id).with(user("service@test.local").roles("SERVICE")))
                .andExpect(status().isForbidden());
        lookup("unknown-token").andExpect(status().isNotFound());
        lookup("").andExpect(status().isBadRequest());
    }

    @Test
    void neverStoresTheTokenItself() throws Exception {
        invite("Anna", "anna@test.local", true);

        var stored = jdbc.queryForObject("select token_hash from staff_invitations", String.class);
        assertThat(stored).hasSize(64).isNotEqualTo(lastToken());
    }

    private UUID invite(String name, String email, boolean active) throws Exception {
        var request = new StaffCreateRequest(name, email, active, Set.of(Role.Name.SERVICE), null);
        var body = mvc.perform(post("/staff").contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(request)))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        return json.readValue(body, StaffResponse.class).id();
    }

    private ResultActions inviteAgain(UUID id) throws Exception {
        return mvc.perform(post("/staff/{id}/invitation", id));
    }

    private void expectInvitation(UUID id, String invitation) throws Exception {
        mvc.perform(get("/staff/{id}", id)).andExpect(jsonPath("$.invitation").value(invitation));
        mvc.perform(get("/staff")).andExpect(jsonPath("$.content[0].invitation").value(invitation));
    }

    private ResultActions lookup(String token) throws Exception {
        return asInvitedPerson("/invitations/lookup", Map.of("token", token));
    }

    private ResultActions accept(String token, String password) throws Exception {
        return asInvitedPerson("/invitations/acceptance", Map.of("token", token, "password", password));
    }

    private ResultActions asInvitedPerson(String path, Map<String, String> body) throws Exception {
        return mvc.perform(post(path).with(anonymous()).contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(body)));
    }

    private ResultActions signIn(String email, String password) throws Exception {
        return mvc.perform(post("/auth/login").with(anonymous()).param("email", email).param("password", password));
    }

    private String lastToken() {
        return tokenIn(sent.getLast().text());
    }

    private static String tokenIn(String text) {
        return text.substring(text.lastIndexOf("#token=") + "#token=".length()).lines().findFirst().orElseThrow();
    }
}
