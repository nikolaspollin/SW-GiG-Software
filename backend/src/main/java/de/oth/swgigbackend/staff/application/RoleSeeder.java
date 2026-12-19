package de.oth.swgigbackend.staff.application;

import de.oth.swgigbackend.staff.domain.Role;
import de.oth.swgigbackend.staff.persistence.RoleRepository;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/** Creates the fixed staff roles when they are missing, in every environment. */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
public class RoleSeeder implements ApplicationRunner {
    private final RoleRepository roleRepository;

    public RoleSeeder(RoleRepository roleRepository) {
        this.roleRepository = roleRepository;
    }

    @Override
    @Transactional
    public void run(ApplicationArguments args) {
        for (var name : Role.Name.values()) {
            if (roleRepository.findByName(name).isEmpty()) {
                roleRepository.save(new Role(name));
            }
        }
    }
}
