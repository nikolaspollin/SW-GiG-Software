package de.oth.swgigbackend.menu.application;

import de.oth.swgigbackend.allergen.application.AllergenService;
import de.oth.swgigbackend.menu.api.dto.GuestMenuResponse;
import de.oth.swgigbackend.menu.api.dto.GuestMenuResponse.CategorySection;
import de.oth.swgigbackend.menu.api.dto.GuestMenuResponse.MenuHeader;
import de.oth.swgigbackend.menu.domain.LifecycleStatus;
import de.oth.swgigbackend.menu.domain.MenuCategory;
import de.oth.swgigbackend.menu.persistence.MenuCategoryRepository;
import de.oth.swgigbackend.product.application.ProductService;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.web.PagedModel;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import static java.util.stream.Collectors.groupingBy;

/** Applies the same serving windows to the menu and guest cart. */
@Service
public class GuestMenuService {
    private static final ZoneId RESTAURANT_ZONE = ZoneId.of("Europe/Berlin");
    private static final int MAX_CATEGORIES_PER_PAGE = 10;

    private final MenuService menuService;
    private final MenuCategoryRepository menuCategories;
    private final ProductService productService;
    private final AllergenService allergenService;

    public GuestMenuService(MenuService menuService, MenuCategoryRepository menuCategories,
                            ProductService productService, AllergenService allergenService) {
        this.menuService = menuService;
        this.menuCategories = menuCategories;
        this.productService = productService;
        this.allergenService = allergenService;
    }

    @Transactional(readOnly = true)
    public GuestMenuResponse getCurrentMenu(Pageable requestedPage, UUID expectedMenuId, Set<UUID> excludedAllergenIds) {
        // Use the same restaurant time for the menu and all of its category windows.
        return getCurrentMenu(requestedPage, expectedMenuId, excludedAllergenIds, LocalDateTime.now(RESTAURANT_ZONE));
    }

    GuestMenuResponse getCurrentMenu(Pageable requestedPage, UUID expectedMenuId, Set<UUID> excludedAllergenIds,
                                     LocalDateTime now) {
        var page = PageRequest.of(requestedPage.getPageNumber(),
                Math.min(requestedPage.getPageSize(), MAX_CATEGORIES_PER_PAGE));

        return menuService.findActiveMenu(now)
                .map(servingMenu -> menuPage(servingMenu, now, page, expectedMenuId, excludedAllergenIds))
                .orElseGet(() -> response(null, Page.empty(page.first())));
    }

    @Transactional(readOnly = true)
    public boolean isOnCurrentMenu(UUID productId) {
        var now = LocalDateTime.now(RESTAURANT_ZONE);

        return menuService.findActiveMenu(now)
                .flatMap(servingMenu -> menuCategories.findByMenuIdAndProductId(servingMenu.menu().getId(), productId)
                        .filter(assignment -> isVisible(assignment, servingMenu, now)))
                .isPresent();
    }

    private GuestMenuResponse menuPage(MenuService.ServingMenu servingMenu, LocalDateTime now, PageRequest page,
                                       UUID expectedMenuId, Set<UUID> excludedAllergenIds) {
        var menu = servingMenu.menu();

        // Only visible categories count towards the page size and total.
        var visibleCategories = menuCategories.findAllByMenuIdOrderByDisplayOrder(menu.getId()).stream()
                .filter(assignment -> isVisible(assignment, servingMenu, now))
                .toList();

        // The expected ID refers to the menu the guest was browsing before this request.
        // After a menu change, start on the first page because the requested page belongs to the previous menu.
        boolean menuChanged = expectedMenuId != null && !menu.getId().equals(expectedMenuId);
        var actualPage = menuChanged || page.getOffset() >= visibleCategories.size() ? page.first() : page;

        int from = (int) actualPage.getOffset();
        int to = Math.min(from + actualPage.getPageSize(), visibleCategories.size());
        // Keep Spring's page metadata while exposing the categories in a separate response field.
        var assignments = new PageImpl<>(visibleCategories.subList(from, to), actualPage, visibleCategories.size());

        // Load matching products for the selected category page in one query.
        var categoryIds = assignments.stream().map(assignment -> assignment.getCategory().getId()).toList();
        var productsByCategory = productService.getActiveProductsByCategoryIds(categoryIds, excludedAllergenIds)
                .stream()
                .collect(groupingBy(product -> product.getCategory().getId()));

        // Build one section per category with its products, keeping categories with no products on the page.
        var sections = assignments.map(assignment -> {
            var category = assignment.getCategory();
            return CategorySection.from(category, productsByCategory.getOrDefault(category.getId(), List.of()));
        });

        return response(MenuHeader.from(menu), sections);
    }

    // An active category is visible during its serving window, which defaults to the menu's window.
    private static boolean isVisible(MenuCategory assignment, MenuService.ServingMenu servingMenu, LocalDateTime now) {
        if (assignment.getCategory().getLifecycleStatus() != LifecycleStatus.ACTIVE) return false;

        var window = assignment.getServingTimeWindow();
        if (window == null) return true;

        var startDate = servingMenu.startDate();
        // For an overnight menu, an earlier category start time belongs to the following day.
        // Assignment validation keeps the category window within the menu's serving window.
        if (window.startTime().isBefore(servingMenu.menu().getServingTimeWindow().startTime()))
            startDate = startDate.plusDays(1);

        return window.contains(startDate, now);
    }

    private GuestMenuResponse response(MenuHeader menu, Page<CategorySection> categories) {
        // Every page offers the full catalogue so guests can adjust their filters at any time.
        return new GuestMenuResponse(menu, categories.getContent(), new PagedModel<>(categories).getMetadata(),
                allergenService.getAllergens());
    }
}
