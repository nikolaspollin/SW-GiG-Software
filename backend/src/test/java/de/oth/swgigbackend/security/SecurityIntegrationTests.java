package de.oth.swgigbackend.security;

import de.oth.swgigbackend.staff.domain.Role;
import de.oth.swgigbackend.staff.domain.Staff;
import de.oth.swgigbackend.staff.persistence.RoleRepository;
import de.oth.swgigbackend.staff.persistence.StaffRepository;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.cookie;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

// Exercises the real filter chain like the Angular client: CSRF cookie, form login, session and role checks.
// The csrf() test helper is avoided on purpose because it swaps the token repository of the shared filter.
@SpringBootTest(properties = "spring.datasource.url=jdbc:h2:mem:security-tests;DB_CLOSE_DELAY=-1")
@AutoConfigureMockMvc
@Import(SecurityIntegrationTests.RoleProbeController.class)
class SecurityIntegrationTests {
    private static final String PASSWORD = "correct-horse";
    private static final String PROBE = "/security-tests/role-probe";

    @Autowired MockMvc mvc;
    @Autowired StaffRepository staff;
    @Autowired RoleRepository roles;
    @Autowired PasswordEncoder passwordEncoder;

    @AfterEach
    void cleanUp() {
        staff.findAll().stream()
                .filter(member -> member.getEmail().endsWith("@test.local"))
                .forEach(staff::delete);
    }

    @Test
    void storesPasswordsOnlyAsBcryptHash() {
        var member = createStaff("hash@test.local", true, Role.Name.SERVICE);
        assertThat(member.getPasswordHash()).isNotEqualTo(PASSWORD).startsWith("$2");
    }

    @Test
    void rejectsAnonymousRequestsWith401() throws Exception {
        mvc.perform(get("/auth/me")).andExpect(status().isUnauthorized());
        mvc.perform(get("/categories")).andExpect(status().isUnauthorized());
    }

    @Test
    void sendsCsrfCookieReadableOutsideApiPath() throws Exception {
        mvc.perform(get("/api/auth/me").contextPath("/api"))
                .andExpect(cookie().exists("XSRF-TOKEN"))
                .andExpect(cookie().path("XSRF-TOKEN", "/"))
                .andExpect(cookie().httpOnly("XSRF-TOKEN", false));
    }

    @Test
    void rejectsLoginWithoutCsrfToken() throws Exception {
        createStaff("nocsrf@test.local", true, Role.Name.SERVICE);
        mvc.perform(post("/auth/login").param("email", "nocsrf@test.local").param("password", PASSWORD))
                .andExpect(status().isForbidden());
    }

    @Test
    void answersEveryFailedLoginTheSameWay() throws Exception {
        createStaff("known@test.local", true, Role.Name.SERVICE);
        createStaff("inactive@test.local", false, Role.Name.SERVICE);

        var wrongPassword = login("known@test.local", "wrong").andReturn().getResponse();
        var unknownEmail = login("unknown@test.local", PASSWORD).andReturn().getResponse();
        var inactive = login("inactive@test.local", PASSWORD).andReturn().getResponse();

        assertThat(wrongPassword.getStatus()).isEqualTo(401);
        assertThat(unknownEmail.getStatus()).isEqualTo(401);
        assertThat(inactive.getStatus()).isEqualTo(401);
        assertThat(unknownEmail.getContentAsString()).isEqualTo(wrongPassword.getContentAsString())
                .isEqualTo(inactive.getContentAsString());
    }

    @Test
    void signsInCaseInsensitivelyAndReturnsCurrentStaff() throws Exception {
        createStaff("manager@test.local", true, Role.Name.MANAGER, Role.Name.SERVICE);
        var session = signIn("Manager@Test.Local");

        mvc.perform(get("/auth/me").session(session))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.email").value("manager@test.local"))
                .andExpect(jsonPath("$.roles.length()").value(2));
    }

    @Test
    void logoutInvalidatesSession() throws Exception {
        createStaff("logout@test.local", true, Role.Name.SERVICE);
        var session = signIn("logout@test.local");

        mvc.perform(withCsrf(post("/auth/logout").session(session), session)).andExpect(status().isNoContent());

        assertThat(session.isInvalid()).isTrue();
        mvc.perform(get("/auth/me").session(new MockHttpSession())).andExpect(status().isUnauthorized());
    }

    @Test
    void rejectsMethodWithPreAuthorizeWhenRoleIsMissing() throws Exception {
        createStaff("service@test.local", true, Role.Name.SERVICE);
        var session = signIn("service@test.local");

        mvc.perform(get(PROBE).session(session)).andExpect(status().isOk());
        mvc.perform(withCsrf(post(PROBE).session(session), session)).andExpect(status().isForbidden());
    }

    @Test
    void serviceCanReadButNotArchiveMenuData() throws Exception {
        createStaff("service@test.local", true, Role.Name.SERVICE);
        var session = signIn("service@test.local");

        for (var path : List.of("/categories", "/menus", "/products")) {
            mvc.perform(get(path).session(session)).andExpect(status().isOk());
            mvc.perform(withCsrf(delete(path + "/{id}", UUID.randomUUID()).session(session), session))
                    .andExpect(status().isForbidden());
        }
    }

    @Test
    void allowsMethodWithPreAuthorizeForMatchingRole() throws Exception {
        createStaff("boss@test.local", true, Role.Name.MANAGER);
        var session = signIn("boss@test.local");

        mvc.perform(withCsrf(post(PROBE).session(session), session)).andExpect(status().isOk());
    }

    @Test
    void rejectsChangesWithoutCsrfTokenEvenWhenSignedIn() throws Exception {
        createStaff("nocsrf-manager@test.local", true, Role.Name.MANAGER);
        var session = signIn("nocsrf-manager@test.local");

        mvc.perform(post(PROBE).session(session)).andExpect(status().isForbidden());
    }

    private Staff createStaff(String email, boolean active, Role.Name... roleNames) {
        var assigned = new HashSet<Role>();
        for (var name : roleNames) assigned.add(roles.findByName(name).orElseThrow());
        var member = new Staff("Test " + email, email, passwordEncoder.encode(PASSWORD), Set.copyOf(assigned));
        member.setActive(active);
        return staff.save(member);
    }

    private ResultActions login(String email, String password) throws Exception {
        return mvc.perform(withCsrf(post("/auth/login").param("email", email).param("password", password), null));
    }

    private MockHttpSession signIn(String email) throws Exception {
        var result = login(email, PASSWORD).andExpect(status().isNoContent()).andReturn();
        return (MockHttpSession) result.getRequest().getSession(false);
    }

    // Like Angular: read the XSRF-TOKEN cookie from a previous response and echo it as header.
    private MockHttpServletRequestBuilder withCsrf(MockHttpServletRequestBuilder request, MockHttpSession session)
            throws Exception {
        var probe = get("/auth/me");
        if (session != null) probe.session(session);
        Cookie token = mvc.perform(probe).andReturn().getResponse().getCookie("XSRF-TOKEN");
        return request.cookie(token).header("X-XSRF-TOKEN", token.getValue());
    }

    /** Test-only endpoint showing the role rule style: reading for every signed-in member, changing only for managers. */
    // Nested in a test class, so component scanning skips it; only the @Import above registers it.
    @RestController
    @RequestMapping("/security-tests/role-probe")
    static class RoleProbeController {
        @GetMapping
        @PreAuthorize("isAuthenticated()")
        void read() {
        }

        @PostMapping
        @PreAuthorize("hasRole('MANAGER')")
        void change() {
        }
    }
}
