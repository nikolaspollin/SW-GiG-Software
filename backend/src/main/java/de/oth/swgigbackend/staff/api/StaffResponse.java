package de.oth.swgigbackend.staff.api;

import de.oth.swgigbackend.staff.domain.Role;
import de.oth.swgigbackend.staff.domain.Staff;
import de.oth.swgigbackend.staff.domain.StaffInvitation;

import java.util.List;
import java.util.UUID;

/** Staff account as returned by the API; the invitation is null once the person has a password. */
public record StaffResponse(UUID id, String name, String email, boolean active, List<Role.Name> roles,
                            boolean procurementContact, StaffInvitation.Status invitation, long version) {
    public static StaffResponse from(Staff staff, StaffInvitation.Status invitation) {
        var roles = staff.getRoles().stream().map(Role::getName).sorted().toList();
        return new StaffResponse(staff.getId(), staff.getName(), staff.getEmail(), staff.isActive(), roles,
                staff.isProcurementContact(), invitation, staff.getVersion());
    }
}
