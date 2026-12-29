package de.oth.swgigbackend.menu.api.dto;

import de.oth.swgigbackend.category.api.CategoryResponse;
import de.oth.swgigbackend.menu.domain.MenuCategory;
import de.oth.swgigbackend.menu.domain.ServingTimeWindow;

import java.util.UUID;

public record MenuCategoryResponse(UUID id, CategoryResponse category, int displayOrder,
                                   ServingTimeWindow servingTimeWindow) {
    public static MenuCategoryResponse from(MenuCategory assignment) {
        return new MenuCategoryResponse(assignment.getId(), CategoryResponse.from(assignment.getCategory()),
                assignment.getDisplayOrder(), assignment.getServingTimeWindow());
    }
}
