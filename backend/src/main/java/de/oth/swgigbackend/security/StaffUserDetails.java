package de.oth.swgigbackend.security;

import de.oth.swgigbackend.staff.domain.Staff;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.userdetails.UserDetails;

import java.util.Collection;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/** Adapts a staff member to the user model that Spring Security checks on login and on every request. */
public class StaffUserDetails implements UserDetails {
    private final UUID id;
    private final String name;
    private final String email;
    private final String passwordHash;
    private final boolean active;
    private final Set<String> roles;

    public StaffUserDetails(Staff staff) {
        this.id = staff.getId();
        this.name = staff.getName();
        this.email = staff.getEmail();
        this.passwordHash = staff.getPasswordHash();
        this.active = staff.isActive();
        this.roles = staff.getRoles().stream().map(role -> role.getName().name()).collect(Collectors.toSet());
    }

    public UUID getId() { return id; }
    public String getName() { return name; }
    public Set<String> getRoles() { return roles; }

    // The ROLE_ prefix lets hasRole("MANAGER") and request.isUserInRole("MANAGER") match.
    @Override
    public Collection<? extends GrantedAuthority> getAuthorities() {
        return roles.stream().map(role -> new SimpleGrantedAuthority("ROLE_" + role)).toList();
    }

    @Override
    public String getPassword() { return passwordHash; }

    @Override
    public String getUsername() { return email; }

    @Override
    public boolean isEnabled() { return active; }
}
