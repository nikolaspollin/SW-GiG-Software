package de.oth.swgigbackend.staff.api;

import de.oth.swgigbackend.staff.domain.Role.Name;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.util.Set;

/** Data a manager enters to create a staff account with an initial password. */
public record StaffCreateRequest(@NotBlank @Size(max = 120) String name,
                                 @NotBlank @Email @Size(max = 255) String email,
                                 // The upper limit is checked in bytes by StaffService, because BCrypt counts bytes.
                                 @NotBlank @Size(min = 8) String initialPassword,
                                 @NotNull Boolean active,
                                 @NotEmpty Set<@NotNull Name> roles,
                                 Boolean procurementContact) {}
