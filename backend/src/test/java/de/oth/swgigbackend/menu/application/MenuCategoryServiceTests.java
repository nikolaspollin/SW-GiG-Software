package de.oth.swgigbackend.menu.application;

import de.oth.swgigbackend.category.application.CategoryNotFoundException;
import de.oth.swgigbackend.category.domain.Category;
import de.oth.swgigbackend.category.persistence.CategoryRepository;
import de.oth.swgigbackend.menu.api.dto.MenuCategoryRequest;
import de.oth.swgigbackend.menu.api.dto.MenuCategoryUpdateRequest;
import de.oth.swgigbackend.menu.api.dto.MenuRequest;
import de.oth.swgigbackend.menu.application.exception.ArchivedMenuException;
import de.oth.swgigbackend.menu.application.exception.MenuCategoryConflictException;
import de.oth.swgigbackend.menu.domain.LifecycleStatus;
import de.oth.swgigbackend.menu.domain.Menu;
import de.oth.swgigbackend.menu.domain.MenuCategory;
import de.oth.swgigbackend.menu.domain.RegularServingDays;
import de.oth.swgigbackend.menu.domain.ServingTimeWindow;
import de.oth.swgigbackend.menu.persistence.MenuCategoryRepository;
import de.oth.swgigbackend.menu.persistence.MenuRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.time.DayOfWeek;
import java.time.LocalTime;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class MenuCategoryServiceTests {
    private final UUID menuId = UUID.randomUUID();
    private final UUID drinksId = UUID.randomUUID();
    private final UUID dessertsId = UUID.randomUUID();

    private final MenuRepository menus = mock(MenuRepository.class);
    private final CategoryRepository categories = mock(CategoryRepository.class);
    private final MenuCategoryRepository assignments = mock(MenuCategoryRepository.class);
    private final MenuCategoryService service = new MenuCategoryService(menus, categories, assignments);

    private final Menu menu = new Menu("Abendkarte", LifecycleStatus.DRAFT,
            new RegularServingDays(Set.of(DayOfWeek.MONDAY)), window("18:00", "02:00"));

    @BeforeEach
    void findMenu() {
        when(menus.findByIdForUpdate(menuId)).thenReturn(Optional.of(menu));
    }

    // A duplicate position in the batch or in a stored assignment rejects the entire request.
    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void rejectsDuplicatePositionWithoutSavingAnyAssignment(boolean existing) {
        var drinks = category(drinksId, LifecycleStatus.ACTIVE);
        var desserts = category(dessertsId, LifecycleStatus.ACTIVE);

        // Map correct mock items to the passed ids
        when(categories.findAllByIdForUpdate(List.of(drinksId, dessertsId))).thenReturn(List.of(drinks, desserts));

        // Create an existing conflict
        if (existing) {
            var otherCategory = category(UUID.randomUUID(), LifecycleStatus.ACTIVE);
            when(assignments.findAllByMenuIdOrderByDisplayOrder(menuId))
                    .thenReturn(List.of(new MenuCategory(menu, otherCategory, 3, null)));
        }

        assertThatThrownBy(() -> service.addMenuCategories(menuId, List.of(
                new MenuCategoryRequest(drinksId, existing ? 1 : 3, null),
                new MenuCategoryRequest(dessertsId, 3, null))))
                .isInstanceOf(MenuCategoryConflictException.class)
                .hasMessageContaining("Display order");
        // Entities must not be saved
        verify(assignments, never()).saveAll(anyList());
    }

    // The same category cannot be added again, even if the requested position is free.
    @Test
    void rejectsCategoryAlreadyAssignedToTheMenu() {
        var drinks = category(drinksId, LifecycleStatus.ACTIVE);

        // Returns requested category from database as it has already been assigned to the menu
        when(categories.findAllByIdForUpdate(List.of(drinksId))).thenReturn(List.of(drinks));
        when(assignments.findAllByMenuIdOrderByDisplayOrder(menuId))
                .thenReturn(List.of(new MenuCategory(menu, drinks, 1, null)));

        assertThatThrownBy(() -> service.addMenuCategories(menuId, List.of(new MenuCategoryRequest(drinksId, 3, null))))
                .isInstanceOf(MenuCategoryConflictException.class)
                .hasMessageContaining("already assigned");
        verify(assignments, never()).saveAll(anyList());
    }

    // A missing second category must not leave the first one assigned.
    @Test
    void rejectsMissingCategoryWithoutSavingAnyAssignment() {
        var drinks = category(drinksId, LifecycleStatus.ACTIVE);

        // Mock no desserts category in database
        when(categories.findAllByIdForUpdate(List.of(drinksId, dessertsId))).thenReturn(List.of(drinks));

        assertThatThrownBy(() -> service.addMenuCategories(menuId, List.of(
                new MenuCategoryRequest(drinksId, 1, null),
                new MenuCategoryRequest(dessertsId, 2, null))))
                .isInstanceOf(CategoryNotFoundException.class);
        // Drinks category must not have been assigned
        verify(assignments, never()).saveAll(anyList());
    }

    // An invalid edit must preserve the previously assigned position and time window.
    @Test
    void rejectsAssignmentEditOutsideMenuWindow() {
        var assignmentId = UUID.randomUUID();
        var previousWindow = window("00:30", "01:30");
        var assignment = new MenuCategory(menu, category(drinksId, LifecycleStatus.ACTIVE), 1, previousWindow);

        when(assignments.findByMenuIdAndId(menuId, assignmentId)).thenReturn(Optional.of(assignment));

        assertThatThrownBy(() -> service.updateMenuCategory(menuId, assignmentId,
                new MenuCategoryUpdateRequest(3, window("00:30", "02:30"))))
                .isInstanceOf(MenuCategoryConflictException.class)
                .hasMessageContaining("within the menu serving time window");
        // Changes must not have been persisted
        assertThat(assignment.getDisplayOrder()).isEqualTo(1);
        assertThat(assignment.getServingTimeWindow()).isEqualTo(previousWindow);
    }

    // Changing the menu's own window must also preserve containment for its stored assignments.
    @Test
    void rejectsMenuUpdateThatWouldExcludeAnAssignment() {
        var menuService = new MenuService(menus, service);

        var assignment = new MenuCategory(menu, category(drinksId, LifecycleStatus.ACTIVE), 1,
                window("00:30", "01:30"));
        // Mock assigned categories for the menu
        when(assignments.findAllByMenuIdOrderByDisplayOrder(menuId)).thenReturn(List.of(assignment));
        var request = new MenuRequest("Geänderte Karte", LifecycleStatus.DRAFT, menu.getServingDays(),
                window("18:00", "01:00"));

        assertThatThrownBy(() -> menuService.updateMenu(menuId, request))
                .isInstanceOf(MenuCategoryConflictException.class);

        assertThat(menu.getName()).isEqualTo("Abendkarte");
        assertThat(menu.getServingTimeWindow()).isEqualTo(window("18:00", "02:00"));
    }

    // An archived menu may still be read, but each assignment mutation must be blocked.
    @Test
    void rejectsAllAssignmentChangesForAnArchivedMenu() {
        menu.setLifecycleStatus(LifecycleStatus.ARCHIVED);
        var assignmentId = UUID.randomUUID();

        assertThatThrownBy(() -> service.addMenuCategories(menuId,
                List.of(new MenuCategoryRequest(drinksId, 1, null))))
                .isInstanceOf(ArchivedMenuException.class);
        assertThatThrownBy(() -> service.updateMenuCategory(menuId, assignmentId,
                new MenuCategoryUpdateRequest(2, null)))
                .isInstanceOf(ArchivedMenuException.class);
        assertThatThrownBy(() -> service.deleteMenuCategory(menuId, assignmentId))
                .isInstanceOf(ArchivedMenuException.class);
        verifyNoInteractions(categories, assignments);
    }

    // Build fake category with predefined id
    private static Category category(UUID id, LifecycleStatus status) {
        var category = mock(Category.class);
        when(category.getId()).thenReturn(id);
        when(category.getLifecycleStatus()).thenReturn(status);
        return category;
    }

    private static ServingTimeWindow window(String start, String end) {
        return new ServingTimeWindow(LocalTime.parse(start), LocalTime.parse(end));
    }
}
