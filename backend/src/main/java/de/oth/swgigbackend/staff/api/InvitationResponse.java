package de.oth.swgigbackend.staff.api;

/** Shows invited staff whose account they are about to activate. */
public record InvitationResponse(String name, String email) {}
