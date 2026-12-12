package de.oth.swgigbackend.security.api;

import de.oth.swgigbackend.security.StaffUserDetails;

import java.util.Set;
import java.util.UUID;

public record CurrentStaffResponse(UUID id, String name, String email, Set<String> roles) {
    public static CurrentStaffResponse from(StaffUserDetails user) {
        return new CurrentStaffResponse(user.getId(), user.getName(), user.getUsername(), user.getRoles());
    }
}
