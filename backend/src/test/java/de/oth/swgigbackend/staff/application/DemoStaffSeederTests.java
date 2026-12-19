package de.oth.swgigbackend.staff.application;

import de.oth.swgigbackend.staff.domain.Role;
import de.oth.swgigbackend.staff.persistence.StaffRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(properties = "spring.datasource.url=jdbc:h2:mem:demo-staff-seeder-tests;DB_CLOSE_DELAY=-1")
@ActiveProfiles("demo-accounts")
class DemoStaffSeederTests {
    @Autowired StaffRepository staff;
    @Autowired PasswordEncoder passwordEncoder;

    @Test
    void createsOneDemoAccountPerRoleInDemoProfile() {
        for (var name : Role.Name.values()) {
            var member = staff.findByEmail(name.name().toLowerCase() + "@gig.local").orElseThrow();
            assertThat(member.getRoles()).extracting(Role::getName).containsExactly(name);
            assertThat(passwordEncoder.matches(DemoStaffSeeder.DEMO_PASSWORD, member.getPasswordHash())).isTrue();
        }
    }
}
