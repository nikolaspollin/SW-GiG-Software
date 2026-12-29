package de.oth.swgigbackend.staff.application;

import de.oth.swgigbackend.staff.api.StaffCreateRequest;
import de.oth.swgigbackend.staff.api.StaffResponse;
import de.oth.swgigbackend.staff.api.StaffUpdateRequest;
import de.oth.swgigbackend.staff.domain.Role;
import de.oth.swgigbackend.staff.domain.Staff;
import de.oth.swgigbackend.staff.persistence.RoleRepository;
import de.oth.swgigbackend.staff.persistence.StaffRepository;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/** Lets managers create, edit, deactivate and search staff accounts and their roles. */
@Service
public class StaffService {
    // BCrypt hashes at most 72 bytes and Spring Security rejects longer passwords with an exception.
    private static final int MAX_PASSWORD_BYTES = 72;

    private final StaffRepository staffRepository;
    private final RoleRepository roleRepository;
    private final PasswordEncoder passwordEncoder;

    public StaffService(StaffRepository staffRepository, RoleRepository roleRepository,
                        PasswordEncoder passwordEncoder) {
        this.staffRepository = staffRepository;
        this.roleRepository = roleRepository;
        this.passwordEncoder = passwordEncoder;
    }

    @Transactional(readOnly = true)
    public Page<StaffResponse> search(String name, Role.Name role, Boolean active, Pageable pageable) {
        // "!" escapes the LIKE wildcards so a search for "50%" finds exactly that text.
        String pattern = "%" + name.strip().replace("!", "!!").replace("%", "!%").replace("_", "!_") + "%";
        return staffRepository.search(pattern, role, active, pageable).map(StaffResponse::from);
    }

    @Transactional(readOnly = true)
    public StaffResponse getStaff(UUID staffId) {
        return StaffResponse.from(requireStaff(staffId));
    }

    @Transactional(readOnly = true)
    public List<String> getActiveProcurementEmails() {
        return staffRepository.findActiveProcurementEmails();
    }

    @Transactional
    public StaffResponse createStaff(StaffCreateRequest request) {
        var email = Staff.normalizeEmail(request.email());
        if (staffRepository.existsByEmail(email))
            throw new DuplicateStaffEmailException();
        // Umlauts and other special characters take more than one byte, so the length in characters is not enough.
        if (request.initialPassword().getBytes(StandardCharsets.UTF_8).length > MAX_PASSWORD_BYTES)
            throw new PasswordTooLongException();

        var staff = new Staff(request.name().strip(), email,
                passwordEncoder.encode(request.initialPassword()), loadRoles(request.roles()));
        staff.setActive(request.active());
        staff.setProcurementContact(Boolean.TRUE.equals(request.procurementContact()));
        return StaffResponse.from(staffRepository.save(staff));
    }

    @Transactional
    public StaffResponse updateStaff(UUID staffId, StaffUpdateRequest request) {
        var staff = requireStaff(staffId);
        var email = Staff.normalizeEmail(request.email());
        if (staffRepository.existsByEmailAndIdNot(email, staffId))
            throw new DuplicateStaffEmailException();

        boolean staysManager = request.active() && request.roles().contains(Role.Name.MANAGER);
        if (!staysManager) requireAnotherActiveManager(staff);

        staff.setName(request.name().strip());
        staff.setEmail(email);
        staff.setActive(request.active());
        staff.setRoles(loadRoles(request.roles()));

        // Clients that omit the new field keep the existing notification setting.
        if (request.procurementContact() != null)
            staff.setProcurementContact(request.procurementContact());

        return StaffResponse.from(staff);
    }

    // Deactivating instead of deleting keeps the person linked to their past orders.
    @Transactional
    public void deactivateStaff(UUID staffId) {
        var staff = requireStaff(staffId);
        requireAnotherActiveManager(staff);
        staff.setActive(false);
    }

    // Without an active manager nobody could manage staff any more, so the last one is protected.
    private void requireAnotherActiveManager(Staff staff) {
        if (!isActiveManager(staff)) return;

        // The lock makes two managers that deactivate each other at the same time wait for one another.
        roleRepository.findByNameForUpdate(Role.Name.MANAGER).orElseThrow();
        if (staffRepository.countActiveWithRole(Role.Name.MANAGER) <= 1)
            throw new LastManagerException();
    }

    private static boolean isActiveManager(Staff staff) {
        return staff.isActive() && staff.getRoles().stream().anyMatch(role -> role.getName() == Role.Name.MANAGER);
    }

    private Set<Role> loadRoles(Set<Role.Name> names) {
        // The roles are seeded at startup, so a missing one is a setup error and not a user error.
        var roles = new HashSet<>(roleRepository.findAllByNameIn(names));
        if (roles.size() != names.size())
            throw new IllegalStateException("Roles are missing in the database: " + names);
        return roles;
    }

    private Staff requireStaff(UUID staffId) {
        return staffRepository.findById(staffId).orElseThrow(StaffNotFoundException::new);
    }
}
