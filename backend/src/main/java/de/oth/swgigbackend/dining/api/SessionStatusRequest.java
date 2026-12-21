package de.oth.swgigbackend.dining.api;

import de.oth.swgigbackend.dining.domain.DiningSession.Status;
import jakarta.validation.constraints.NotNull;

/** Ends a session as closed (normal visit) or cancelled (opened by mistake). */
public record SessionStatusRequest(@NotNull Status status) {}
