package de.oth.swgigbackend.staff.api;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/** Token of an invitation link and the password the invited person chose. */
public record InvitationAcceptRequest(@NotBlank @Size(max = 200) String token,
                                      // The upper limit is checked in bytes by StaffPasswords.
                                      @NotBlank @Size(min = 8) String password) {}
