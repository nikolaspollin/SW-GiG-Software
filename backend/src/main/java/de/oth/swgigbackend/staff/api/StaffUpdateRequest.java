package de.oth.swgigbackend.staff.api;

import de.oth.swgigbackend.staff.domain.Role.Name;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.util.Set;

/** Data a manager may change on an existing staff account, without the password; version is the one the editor saw. */
public record StaffUpdateRequest(@NotNull Long version,
                                 @NotBlank @Size(max = 120) String name,
                                 @NotBlank @Email @Size(max = 255) String email,
                                 @NotNull Boolean active,
                                 @NotEmpty Set<@NotNull Name> roles,
                                 Boolean procurementContact) {}
