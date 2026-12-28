package de.oth.swgigbackend.staff.api;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/** New name of the signed-in person; roles are left out on purpose, only managers assign them. */
public record AccountNameRequest(@NotBlank @Size(max = 120) String name) {}
