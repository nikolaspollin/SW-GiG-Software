package de.oth.swgigbackend.staff.application;

import de.oth.swgigbackend.staff.domain.Role;
import de.oth.swgigbackend.staff.domain.Staff;
import de.oth.swgigbackend.staff.persistence.RoleRepository;
import de.oth.swgigbackend.staff.persistence.StaffRepository;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.context.annotation.Profile;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.util.Set;

/** Creates one demo account per role when they are missing, only in the demo-accounts profile. */
@Component
@Profile("demo-accounts")
// Runs after RoleSeeder, because every demo account needs its role.
@Order(Ordered.HIGHEST_PRECEDENCE + 1)
public class DemoStaffSeeder implements ApplicationRunner {
    static final String DEMO_PASSWORD = "gig-demo";

    private final RoleRepository roleRepository;
    private final StaffRepository staffRepository;
    private final PasswordEncoder passwordEncoder;

    public DemoStaffSeeder(RoleRepository roleRepository, StaffRepository staffRepository,
                           PasswordEncoder passwordEncoder) {
        this.roleRepository = roleRepository;
        this.staffRepository = staffRepository;
        this.passwordEncoder = passwordEncoder;
    }

    @Override
    @Transactional
    public void run(ApplicationArguments args) {
        for (var name : Role.Name.values()) {
            var email = name.name().toLowerCase() + "@gig.local";
            if (staffRepository.findByEmail(email).isEmpty()) {
                var role = roleRepository.findByName(name).orElseThrow();
                var displayName = "Demo " + name.name().charAt(0) + name.name().substring(1).toLowerCase();
                staffRepository.save(new Staff(displayName, email, passwordEncoder.encode(DEMO_PASSWORD), Set.of(role)));
            }
        }
    }
}
