package de.oth.swgigbackend.staff.application;

import java.util.UUID;

/** A new invitation with its secret token, which exists only here and in the email. */
public record IssuedInvitation(UUID staffId, String name, String email, boolean active, String token) {}
