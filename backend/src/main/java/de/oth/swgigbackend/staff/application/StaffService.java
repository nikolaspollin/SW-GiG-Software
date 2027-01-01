package de.oth.swgigbackend.staff.application;

import de.oth.swgigbackend.staff.api.StaffCreateRequest;
import de.oth.swgigbackend.staff.api.StaffResponse;
import de.oth.swgigbackend.staff.api.StaffUpdateRequest;
import de.oth.swgigbackend.staff.domain.Role;
import de.oth.swgigbackend.staff.domain.Staff;
import de.oth.swgigbackend.staff.domain.StaffInvitation;
import de.oth.swgigbackend.staff.persistence.RoleRepository;
import de.oth.swgigbackend.staff.persistence.StaffInvitationRepository;
import de.oth.swgigbackend.staff.persistence.StaffRepository;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/** Lets managers create, edit, deactivate and search staff accounts and their roles. */
@Service
public class StaffService {
    private final StaffRepository staffRepository;
    private final RoleRepository roleRepository;
    private final StaffInvitationRepository invitationRepository;
    private final StaffInvitationService invitationService;
    private final StaffPasswords passwords;

    public StaffService(StaffRepository staffRepository, RoleRepository roleRepository,
                        StaffInvitationRepository invitationRepository, StaffInvitationService invitationService,
                        StaffPasswords passwords) {
        this.staffRepository = staffRepository;
        this.roleRepository = roleRepository;
        this.invitationRepository = invitationRepository;
        this.invitationService = invitationService;
        this.passwords = passwords;
    }

    @Transactional(readOnly = true)
    public Page<StaffResponse> search(String name, Role.Name role, Boolean active, Pageable pageable) {
        // "!" escapes the LIKE wildcards so a search for "50%" finds exactly that text.
        String pattern = "%" + name.strip().replace("!", "!!").replace("%", "!%").replace("_", "!_") + "%";
        var page = staffRepository.search(pattern, role, active, pageable);
        // One query for the whole page instead of one per person.
        var invitations = openInvitations(page.map(Staff::getId).getContent());
        return page.map(staff -> StaffResponse.from(staff, invitations.get(staff.getId())));
    }

    @Transactional(readOnly = true)
    public StaffResponse getStaff(UUID staffId) {
        return toResponse(requireStaff(staffId));
    }

    @Transactional(readOnly = true)
    public List<String> getActiveProcurementEmails() {
        return staffRepository.findActiveProcurementEmails();
    }

    /** Saves the account without a usable password; the caller sends the returned invitation. */
    @Transactional
    public IssuedInvitation createStaff(StaffCreateRequest request) {
        var email = Staff.normalizeEmail(request.email());
        if (staffRepository.existsByEmail(email))
            throw new DuplicateStaffEmailException();

        var staff = new Staff(request.name().strip(), email,
                passwords.unknownPasswordHash(), loadRoles(request.roles()));
        staff.setActive(request.active());
        staff.setProcurementContact(Boolean.TRUE.equals(request.procurementContact()));
        return invitationService.issueFirst(staffRepository.save(staff));
    }

    @Transactional
    public StaffResponse updateStaff(UUID staffId, StaffUpdateRequest request) {
        var staff = requireStaff(staffId);
        if (staff.getVersion() != request.version())
            throw new StaffVersionConflictException();
        var email = Staff.normalizeEmail(request.email());
        if (staffRepository.existsByEmailAndIdNot(email, staffId))
            throw new DuplicateStaffEmailException();

        boolean staysManager = request.active() && request.roles().contains(Role.Name.MANAGER);
        if (!staysManager) requireAnotherActiveManager(staff);

        if (!staff.getEmail().equals(email)) invitationService.withdrawLink(staffId);

        staff.setName(request.name().strip());
        staff.setEmail(email);
        staff.setActive(request.active());
        staff.setRoles(loadRoles(request.roles()));

        // Clients that omit the new field keep the existing notification setting.
        if (request.procurementContact() != null)
            staff.setProcurementContact(request.procurementContact());
        // Flush now so the response carries the new version.
        staffRepository.flush();
        return toResponse(staff);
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
        if (staffRepository.countOthersAbleToSignInWithRole(Role.Name.MANAGER, staff.getId()) == 0)
            throw new LastManagerException();
    }

    private static boolean isActiveManager(Staff staff) {
        return staff.isActive() && staff.getRoles().stream().anyMatch(role -> role.getName() == Role.Name.MANAGER);
    }

    private StaffResponse toResponse(Staff staff) {
        return StaffResponse.from(staff, openInvitations(List.of(staff.getId())).get(staff.getId()));
    }

    private Map<UUID, StaffInvitation.Status> openInvitations(List<UUID> staffIds) {
        var now = Instant.now();
        return invitationRepository.findOpenByStaffIds(staffIds).stream()
                .collect(Collectors.toMap(invitation -> invitation.getStaff().getId(),
                        invitation -> invitation.getStatus(now)));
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
