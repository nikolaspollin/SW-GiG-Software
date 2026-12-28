package de.oth.swgigbackend.staff.api;

import de.oth.swgigbackend.staff.domain.Role;
import de.oth.swgigbackend.staff.domain.Staff;

import java.util.List;
import java.util.UUID;

/** Staff account as returned by the API, without the password hash. */
public record StaffResponse(UUID id, String name, String email, boolean active, List<Role.Name> roles,
                            boolean procurementContact) {
    public static StaffResponse from(Staff staff) {
        var roles = staff.getRoles().stream().map(Role::getName).sorted().toList();
        return new StaffResponse(staff.getId(), staff.getName(), staff.getEmail(), staff.isActive(), roles,
                staff.isProcurementContact());
    }
}
