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
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;

import java.util.HashSet;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

// Changes to an account must reach sessions that are already signed in, not only the next login.
@SpringBootTest(properties = "spring.datasource.url=jdbc:h2:mem:active-staff-tests;DB_CLOSE_DELAY=-1")
@AutoConfigureMockMvc
class ActiveStaffSessionTests {
    private static final String PASSWORD = "correct-horse";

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
    void endsRunningSessionWhenAccountIsDeactivated() throws Exception {
        var member = createStaff("fired@test.local", Role.Name.MANAGER);
        var session = signIn("fired@test.local");
        mvc.perform(get("/staff").session(session)).andExpect(status().isOk());

        member.setActive(false);
        staff.save(member);

        mvc.perform(get("/staff").session(session)).andExpect(status().isUnauthorized());
        assertThat(session.isInvalid()).isTrue();
    }

    @Test
    void endsRunningSessionWhenAccountIsDeleted() throws Exception {
        var member = createStaff("deleted@test.local", Role.Name.SERVICE);
        var session = signIn("deleted@test.local");

        staff.delete(member);

        mvc.perform(get("/auth/me").session(session)).andExpect(status().isUnauthorized());
        assertThat(session.isInvalid()).isTrue();
    }

    @Test
    void appliesRemovedManagerRoleToRunningSession() throws Exception {
        var member = createStaff("demoted@test.local", Role.Name.MANAGER);
        var session = signIn("demoted@test.local");
        mvc.perform(get("/staff").session(session)).andExpect(status().isOk());

        member.setRoles(Set.of(roles.findByName(Role.Name.SERVICE).orElseThrow()));
        staff.save(member);

        mvc.perform(get("/staff").session(session)).andExpect(status().isForbidden());
        mvc.perform(get("/auth/me").session(session))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.roles.length()").value(1))
                .andExpect(jsonPath("$.roles[0]").value("SERVICE"));
    }

    @Test
    void appliesAddedManagerRoleToRunningSession() throws Exception {
        var member = createStaff("promoted@test.local", Role.Name.SERVICE);
        var session = signIn("promoted@test.local");
        mvc.perform(get("/staff").session(session)).andExpect(status().isForbidden());

        member.setRoles(Set.of(roles.findByName(Role.Name.MANAGER).orElseThrow()));
        staff.save(member);

        mvc.perform(get("/staff").session(session)).andExpect(status().isOk());
    }

    private Staff createStaff(String email, Role.Name... roleNames) {
        var assigned = new HashSet<Role>();
        for (var name : roleNames) assigned.add(roles.findByName(name).orElseThrow());
        return staff.save(new Staff("Test " + email, email, passwordEncoder.encode(PASSWORD), assigned));
    }

    // Signs in like Angular: read the XSRF-TOKEN cookie first and send it back as header.
    private MockHttpSession signIn(String email) throws Exception {
        Cookie token = mvc.perform(get("/auth/me")).andReturn().getResponse().getCookie("XSRF-TOKEN");
        var result = mvc.perform(post("/auth/login").param("email", email).param("password", PASSWORD)
                        .cookie(token).header("X-XSRF-TOKEN", token.getValue()))
                .andExpect(status().isNoContent())
                .andReturn();
        return (MockHttpSession) result.getRequest().getSession(false);
    }
}
