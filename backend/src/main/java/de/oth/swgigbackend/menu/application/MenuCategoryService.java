package de.oth.swgigbackend.menu.application;

import de.oth.swgigbackend.category.application.CategoryNotFoundException;
import de.oth.swgigbackend.category.domain.Category;
import de.oth.swgigbackend.category.persistence.CategoryRepository;
import de.oth.swgigbackend.menu.api.dto.MenuCategoryRequest;
import de.oth.swgigbackend.menu.api.dto.MenuCategoryResponse;
import de.oth.swgigbackend.menu.api.dto.MenuCategoryUpdateRequest;
import de.oth.swgigbackend.menu.application.exception.ArchivedMenuException;
import de.oth.swgigbackend.menu.application.exception.MenuCategoryConflictException;
import de.oth.swgigbackend.menu.application.exception.MenuCategoryNotFoundException;
import de.oth.swgigbackend.menu.application.exception.MenuNotFoundException;
import de.oth.swgigbackend.menu.domain.LifecycleStatus;
import de.oth.swgigbackend.menu.domain.Menu;
import de.oth.swgigbackend.menu.domain.MenuCategory;
import de.oth.swgigbackend.menu.domain.ServingTimeWindow;
import de.oth.swgigbackend.menu.persistence.MenuCategoryRepository;
import de.oth.swgigbackend.menu.persistence.MenuRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;

import static java.util.Comparator.comparingInt;
import static java.util.stream.Collectors.toMap;

@Service
public class MenuCategoryService {

    private final MenuRepository menuRepository;
    private final CategoryRepository categoryRepository;
    private final MenuCategoryRepository menuCategoryRepository;

    public MenuCategoryService(MenuRepository menuRepository, CategoryRepository categoryRepository,
                               MenuCategoryRepository menuCategoryRepository) {
        this.menuRepository = menuRepository;
        this.categoryRepository = categoryRepository;
        this.menuCategoryRepository = menuCategoryRepository;
    }

    @Transactional(readOnly = true)
    public List<MenuCategoryResponse> getMenuCategories(UUID menuId) {
        if (!menuRepository.existsById(menuId))
            throw new MenuNotFoundException();

        return menuCategoryRepository.findAllByMenuIdOrderByDisplayOrder(menuId).stream()
                .map(MenuCategoryResponse::from)
                .toList();
    }

    @Transactional
    public List<MenuCategoryResponse> addMenuCategories(UUID menuId, List<MenuCategoryRequest> requests) {
        var menu = requireEditableMenu(menuId);

        // Lock categories for updates and supply them as a map
        // MenuCategoryRequest doesn't contain the actual category object
        var categoryIds = requests.stream().map(MenuCategoryRequest::categoryId).distinct().toList();
        var categoriesById = categoryRepository.findAllByIdForUpdate(categoryIds)
                .stream().collect(toMap(Category::getId, Function.identity()));

        // Find already existing assignments for a menu
        Set<UUID> usedCategories = new HashSet<>();
        Set<Integer> usedPositions = new HashSet<>();

        for (var assignment : menuCategoryRepository.findAllByMenuIdOrderByDisplayOrder(menuId)) {
            usedCategories.add(assignment.getCategory().getId());
            usedPositions.add(assignment.getDisplayOrder());
        }

        // Check the whole batch against both existing assignments and earlier entries in the request.
        // One conflict blocks the entire batch
        var assignments = new ArrayList<MenuCategory>();

        for (var request : requests) {
            var category = categoriesById.get(request.categoryId());

            if (category == null) throw new CategoryNotFoundException();

            if (category.getLifecycleStatus() == LifecycleStatus.ARCHIVED)
                throw new MenuCategoryConflictException("Archived categories cannot be added to a menu");

            if (!usedCategories.add(request.categoryId()))
                throw new MenuCategoryConflictException("Category is already assigned to this menu: " + request.categoryId());

            if (!usedPositions.add(request.displayOrder()))
                throw positionConflict(request.displayOrder());

            // Checks if the category window is inside the menu window
            validateCategoryWindow(menu.getServingTimeWindow(), request.servingTimeWindow());

            // Valid entry / happy path
            assignments.add(new MenuCategory(menu, category, request.displayOrder(), request.servingTimeWindow()));
        }

        return menuCategoryRepository.saveAll(assignments)
                .stream()
                .sorted(comparingInt(MenuCategory::getDisplayOrder))
                .map(MenuCategoryResponse::from)
                .toList();
    }

    @Transactional
    public MenuCategoryResponse updateMenuCategory(UUID menuId, UUID assignmentId, MenuCategoryUpdateRequest request) {
        var menu = requireEditableMenu(menuId);
        var assignment = requireMenuCategory(menuId, assignmentId);

        // Check if display position is already taken by another category
        if (menuCategoryRepository.existsByMenuIdAndDisplayOrderAndIdNot(menuId, request.displayOrder(), assignmentId))
            throw positionConflict(request.displayOrder());

        validateCategoryWindow(menu.getServingTimeWindow(), request.servingTimeWindow());

        // Hibernate automatically handles the update
        assignment.update(request.displayOrder(), request.servingTimeWindow());
        return MenuCategoryResponse.from(assignment);
    }

    @Transactional
    public void deleteMenuCategory(UUID menuId, UUID assignmentId) {
        // Fetch menu to check if it exists & lock it
        // Throws on archived target menu
        requireEditableMenu(menuId);

        menuCategoryRepository.delete(requireMenuCategory(menuId, assignmentId));
    }

    // Called during a menu update while the caller holds the lock on that menu.
    void validateWindowsForMenu(UUID menuId, ServingTimeWindow menuWindow) {
        for (var assignment : menuCategoryRepository.findAllByMenuIdOrderByDisplayOrder(menuId))
            validateCategoryWindow(menuWindow, assignment.getServingTimeWindow());
    }

    private Menu requireEditableMenu(UUID menuId) {
        var menu = menuRepository.findByIdForUpdate(menuId).orElseThrow(MenuNotFoundException::new);

        if (menu.getLifecycleStatus() == LifecycleStatus.ARCHIVED)
            throw new ArchivedMenuException("Archived menus cannot change category assignments");

        return menu;
    }

    // Fetches and checks if MenuCategory is assigned to the correct menu
    private MenuCategory requireMenuCategory(UUID menuId, UUID assignmentId) {
        return menuCategoryRepository.findByMenuIdAndId(menuId, assignmentId)
                .orElseThrow(MenuCategoryNotFoundException::new);
    }

    private static MenuCategoryConflictException positionConflict(int position) {
        return new MenuCategoryConflictException("Display order is already used in this menu: " + position);
    }

    private static void validateCategoryWindow(ServingTimeWindow menuWindow, ServingTimeWindow categoryWindow) {
        if (categoryWindow != null && !menuWindow.contains(categoryWindow))
            throw new MenuCategoryConflictException("Category serving time window must be within the menu serving time window");
    }
}
