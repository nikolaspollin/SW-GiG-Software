package de.oth.swgigbackend.staff.application;

import de.oth.swgigbackend.staff.domain.Role;
import de.oth.swgigbackend.staff.persistence.RoleRepository;
import de.oth.swgigbackend.staff.persistence.StaffRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(properties = "spring.datasource.url=jdbc:h2:mem:role-seeder-tests;DB_CLOSE_DELAY=-1")
class RoleSeederTests {
    @Autowired RoleRepository roles;
    @Autowired StaffRepository staff;

    @Test
    void createsAllRolesButNoDemoAccountsWithoutDemoProfile() {
        for (var name : Role.Name.values()) {
            assertThat(roles.findByName(name)).isPresent();
        }
        assertThat(staff.findByEmail("manager@gig.local")).isEmpty();
    }
}
