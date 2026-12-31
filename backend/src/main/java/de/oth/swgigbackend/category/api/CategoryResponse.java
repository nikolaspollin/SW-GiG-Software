package de.oth.swgigbackend.category.api;

import de.oth.swgigbackend.category.domain.Category;
import de.oth.swgigbackend.extra.api.ExtraDetails;
import de.oth.swgigbackend.menu.domain.LifecycleStatus;

import java.util.List;
import java.util.UUID;

public record CategoryResponse(UUID id, String displayName, String internalName,
                               LifecycleStatus lifecycleStatus, List<ExtraDetails> extras) {
    public static CategoryResponse from(Category category) {
        return new CategoryResponse(
                category.getId(),
                category.getDisplayName(),
                category.getInternalName(),
                category.getLifecycleStatus(),
                category.getExtras().stream().map(ExtraDetails::from).toList());
    }
}
