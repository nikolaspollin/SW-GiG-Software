package de.oth.swgigbackend.staff.api;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/** Token of an invitation link; it travels in the body, because URLs end up in access logs. */
public record InvitationLookupRequest(@NotBlank @Size(max = 200) String token) {}
