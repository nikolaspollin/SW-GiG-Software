package de.oth.swgigbackend.staff.application;

import de.oth.swgigbackend.staff.api.StaffCreateRequest;
import de.oth.swgigbackend.staff.api.StaffUpdateRequest;
import de.oth.swgigbackend.staff.domain.Role;
import de.oth.swgigbackend.staff.domain.Staff;
import de.oth.swgigbackend.staff.persistence.RoleRepository;
import de.oth.swgigbackend.staff.persistence.StaffInvitationRepository;
import de.oth.swgigbackend.staff.persistence.StaffRepository;
import org.junit.jupiter.api.Test;

import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

// Service unit tests with repository mocks: business rules without Spring context or database.
class StaffServiceTests {
    private final UUID staffId = UUID.randomUUID();
    private final Role manager = new Role(Role.Name.MANAGER);
    private final Role service = new Role(Role.Name.SERVICE);
    private final StaffRepository staffRepository = mock(StaffRepository.class);
    private final RoleRepository roleRepository = mock(RoleRepository.class);
    private final StaffService staffService =
            new StaffService(staffRepository, roleRepository, mock(StaffInvitationRepository.class),
                    mock(StaffInvitationService.class), mock(StaffPasswords.class));

    @Test
    void rejectsDuplicateEmailBeforeSaving() {
        when(staffRepository.existsByEmail("anna@test.local")).thenReturn(true);

        assertThatThrownBy(() -> staffService.createStaff(new StaffCreateRequest(
                "Anna", "Anna@Test.Local", true, Set.of(Role.Name.SERVICE), null)))
                .isInstanceOf(DuplicateStaffEmailException.class);

        verify(staffRepository, never()).save(any());
    }

    @Test
    void refusesToDeactivateTheLastActiveManager() {
        var member = staffWith(manager);
        when(staffRepository.findById(staffId)).thenReturn(Optional.of(member));
        when(roleRepository.findByNameForUpdate(Role.Name.MANAGER)).thenReturn(Optional.of(manager));
        when(staffRepository.countOthersAbleToSignInWithRole(eq(Role.Name.MANAGER), any())).thenReturn(0L);

        assertThatThrownBy(() -> staffService.deactivateStaff(staffId)).isInstanceOf(LastManagerException.class);
        assertThat(member.isActive()).isTrue();
    }

    @Test
    void refusesToRemoveManagerRoleFromTheLastActiveManager() {
        var member = staffWith(manager);
        when(staffRepository.findById(staffId)).thenReturn(Optional.of(member));
        when(roleRepository.findByNameForUpdate(Role.Name.MANAGER)).thenReturn(Optional.of(manager));
        when(staffRepository.countOthersAbleToSignInWithRole(eq(Role.Name.MANAGER), any())).thenReturn(0L);

        assertThatThrownBy(() -> staffService.updateStaff(staffId, new StaffUpdateRequest(
                0L, "Boss", "boss@test.local", true, Set.of(Role.Name.SERVICE), null)))
                .isInstanceOf(LastManagerException.class);
        assertThat(member.getRoles()).containsExactly(manager);
    }

    @Test
    void deactivatesOtherStaffWithoutManagerCheck() {
        var member = staffWith(service);
        when(staffRepository.findById(staffId)).thenReturn(Optional.of(member));

        staffService.deactivateStaff(staffId);

        assertThat(member.isActive()).isFalse();
        verify(roleRepository, never()).findByNameForUpdate(any());
    }

    @Test
    void reportsUnknownStaff() {
        when(staffRepository.findById(staffId)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> staffService.deactivateStaff(staffId)).isInstanceOf(StaffNotFoundException.class);
    }

    private static Staff staffWith(Role role) {
        return new Staff("Boss", "boss@test.local", "hash", Set.of(role));
    }
}
