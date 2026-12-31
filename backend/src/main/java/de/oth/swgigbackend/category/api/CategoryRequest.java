package de.oth.swgigbackend.category.api;

import de.oth.swgigbackend.extra.api.ExtraDetails;
import de.oth.swgigbackend.menu.domain.LifecycleStatus;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.util.List;

public record CategoryRequest(@NotBlank @Size(max = 255) String displayName,
                              @NotBlank @Size(max = 255) String internalName,
                              @NotNull LifecycleStatus lifecycleStatus,
                              List<@NotNull @Valid ExtraDetails> extras) {
}
