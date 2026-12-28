package de.oth.swgigbackend.staff.api;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/** Current and new password of the signed-in person. */
public record AccountPasswordRequest(@NotBlank String currentPassword,
                                     // The upper limit is checked in bytes by StaffPasswords.
                                     @NotBlank @Size(min = 8) String newPassword) {}
