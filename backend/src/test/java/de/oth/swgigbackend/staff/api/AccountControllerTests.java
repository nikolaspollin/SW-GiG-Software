package de.oth.swgigbackend.staff.api;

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
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import tools.jackson.databind.json.JsonMapper;

import java.util.Set;
import java.util.concurrent.CompletableFuture;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.doAnswer;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.anonymous;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

// HTTP integration tests for /account: people change their own name and password, but nothing else.
@SpringBootTest(properties = "spring.datasource.url=jdbc:h2:mem:account-tests;DB_CLOSE_DELAY=-1")
@AutoConfigureMockMvc
@WithManagerSession
class AccountControllerTests {
    private static final String PASSWORD = "old-password";

    @Autowired MockMvc mvc;
    @Autowired JsonMapper json;
    @Autowired StaffRepository staff;
    @Autowired RoleRepository roles;
    @Autowired JdbcTemplate jdbc;
    @MockitoSpyBean PasswordEncoder passwordEncoder;

    private Staff anna;

    @BeforeEach
    void createAnna() {
        var service = roles.findByName(Role.Name.SERVICE).orElseThrow();
        anna = staff.save(new Staff("Anna", "anna@test.local", passwordEncoder.encode(PASSWORD), Set.of(service)));
    }

    @AfterEach
    void cleanUp() {
        staff.deleteAll();
    }

    @Test
    void changesTheOwnNameVisibleOnTheNextRequest() throws Exception {
        change("/account/name", new AccountNameRequest("  Anna Neu ")).andExpect(status().isNoContent());

        mvc.perform(get("/auth/me").with(user(new StaffUserDetails(anna))))
                .andExpect(jsonPath("$.name").value("Anna Neu"));
        change("/account/name", new AccountNameRequest(" ")).andExpect(status().isBadRequest());
    }

    @Test
    void cannotChangeRolesOrEmail() throws Exception {
        // Depending on the configuration unknown fields are rejected or ignored; they must never have an effect.
        mvc.perform(put("/account/name").with(user(new StaffUserDetails(anna)))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"name\":\"Anna\",\"roles\":[\"MANAGER\"],\"email\":\"boss@test.local\"}"));

        var saved = staff.findById(anna.getId()).orElseThrow();
        assertThat(saved.getRoles()).extracting(Role::getName).containsExactly(Role.Name.SERVICE);
        assertThat(saved.getEmail()).isEqualTo("anna@test.local");
    }

    @Test
    void changesThePasswordOnlyWithTheCurrentOne() throws Exception {
        change("/account/password", new AccountPasswordRequest("wrong", "new-password"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value("Das aktuelle Passwort ist falsch."));
        assertThat(passwordMatches(PASSWORD)).isTrue();

        change("/account/password", new AccountPasswordRequest(PASSWORD, "new-password"))
                .andExpect(status().isNoContent());
        assertThat(passwordMatches("new-password")).isTrue();
    }

    @Test
    void changingThePasswordDoesNotUndoADeactivationAtTheSameMoment() throws Exception {
        // The manager's transaction commits while the new password is being hashed.
        doAnswer(call -> {
            // Another thread, because this one would join the transaction under test.
            CompletableFuture.runAsync(() -> jdbc.update(
                    "update staff set active = false, version = version + 1 where id = ?", anna.getId())).join();
            return call.callRealMethod();
        }).when(passwordEncoder).encode("new-password");

        change("/account/password", new AccountPasswordRequest(PASSWORD, "new-password"))
                .andExpect(status().isConflict());

        assertThat(staff.findById(anna.getId()).orElseThrow().isActive()).isFalse();
        assertThat(passwordMatches(PASSWORD)).isTrue();
    }

    @Test
    void rejectsUnsuitableNewPasswords() throws Exception {
        change("/account/password", new AccountPasswordRequest(PASSWORD, "short")).andExpect(status().isBadRequest());
        change("/account/password", new AccountPasswordRequest(PASSWORD, "ä".repeat(40)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value("Das Passwort ist zu lang."));
        assertThat(passwordMatches(PASSWORD)).isTrue();
    }

    @Test
    void requiresALogin() throws Exception {
        mvc.perform(put("/account/name").with(anonymous()).contentType(MediaType.APPLICATION_JSON)
                .content("{\"name\":\"X\"}")).andExpect(status().isUnauthorized());
    }

    private ResultActions change(String path, Object body) throws Exception {
        return mvc.perform(put(path).with(user(new StaffUserDetails(anna))).contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(body)));
    }

    private boolean passwordMatches(String password) {
        return passwordEncoder.matches(password, staff.findById(anna.getId()).orElseThrow().getPasswordHash());
    }
}
