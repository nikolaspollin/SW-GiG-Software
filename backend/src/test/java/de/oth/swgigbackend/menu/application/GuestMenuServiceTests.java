package de.oth.swgigbackend.menu.application;

import de.oth.swgigbackend.allergen.api.AllergenResponse;
import de.oth.swgigbackend.allergen.application.AllergenService;
import de.oth.swgigbackend.allergen.domain.Allergen;
import de.oth.swgigbackend.category.domain.Category;
import de.oth.swgigbackend.menu.domain.LifecycleStatus;
import de.oth.swgigbackend.menu.domain.Menu;
import de.oth.swgigbackend.menu.domain.MenuCategory;
import de.oth.swgigbackend.menu.domain.ServingTimeWindow;
import de.oth.swgigbackend.menu.persistence.MenuCategoryRepository;
import de.oth.swgigbackend.product.application.ProductService;
import de.oth.swgigbackend.product.domain.Product;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.data.domain.PageRequest;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.only;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class GuestMenuServiceTests {
    private static final LocalDate MENU_START_DATE = LocalDate.of(2026, 12, 25);

    private final MenuService menuService = mock(MenuService.class);
    private final MenuCategoryRepository assignments = mock(MenuCategoryRepository.class);
    private final ProductService productService = mock(ProductService.class);
    private final AllergenService allergenService = mock(AllergenService.class);
    private final GuestMenuService service = new GuestMenuService(menuService, assignments, productService, allergenService);

    // A category window starting after midnight belongs to the day after the menu started.
    @ParameterizedTest
    @CsvSource({"00:29, 0", "00:30, 1", "01:00, 0"})
    void showsCategoryDuringItsOwnWindow(String time, int visibleCategories) {
        var now = MENU_START_DATE.plusDays(1).atTime(LocalTime.parse(time));
        servingCategory(now, window("00:30", "01:00"));

        var response = service.getCurrentMenu(PageRequest.of(0, 4), null, Set.of(), now);

        assertThat(response.categories()).hasSize(visibleCategories);
        assertThat(response.page().totalElements()).isEqualTo(visibleCategories);
    }

    // With no serving menu, return an empty first page without looking up categories or products.
    @Test
    void returnsEmptyPageWhenNoMenuIsServing() {
        var now = MENU_START_DATE.atTime(18, 0);
        when(menuService.findActiveMenu(now)).thenReturn(Optional.empty());

        var response = service.getCurrentMenu(PageRequest.of(2, 4), null, Set.of(), now);

        assertThat(response.menu()).isNull();
        assertThat(response.categories()).isEmpty();
        assertThat(response.page().number()).isZero();
        assertThat(response.page().totalElements()).isZero();
        verifyNoInteractions(assignments, productService);
    }

    // Load products only for the selected category page and put them in the matching section.
    @Test
    void fetchesProductsForTheRequestedPage() {
        var now = MENU_START_DATE.atTime(23, 0);

        // The helper tells the MenuService mock which menu is serving at this time.
        var drinkAssignment = servingCategory(now, null);
        var menu = drinkAssignment.getMenu();

        // With one category per page, drinks come first and desserts are on the requested page.
        var desserts = category("Desserts");
        var dessertAssignment = new MenuCategory(menu, desserts, 2, null);

        when(assignments.findAllByMenuIdOrderByDisplayOrder(menu.getId()))
                .thenReturn(List.of(drinkAssignment, dessertAssignment));

        var categoryIds = List.of(desserts.getId());
        var excludedAllergenIds = Set.of(UUID.randomUUID());
        var cake = new Product("Apfelkuchen", null, new BigDecimal("4.25"),
                LifecycleStatus.ACTIVE, true, desserts);
        cake.setAllergens(List.of(new Allergen("Weizen")));
        when(productService.getActiveProductsByCategoryIds(categoryIds, excludedAllergenIds)).thenReturn(List.of(cake));

        var response = service.getCurrentMenu(PageRequest.of(1, 1), menu.getId(), excludedAllergenIds, now);

        // Fetch the dessert category's products with the guest's exclusions and include their allergen labels.
        verify(productService, only()).getActiveProductsByCategoryIds(categoryIds, excludedAllergenIds);
        assertThat(response.categories()).singleElement().satisfies(section -> {
            assertThat(section.id()).isEqualTo(desserts.getId());
            assertThat(section.products()).singleElement().satisfies(product -> {
                assertThat(product.name()).isEqualTo("Apfelkuchen");
                assertThat(product.allergens()).extracting(AllergenResponse::name).containsExactly("Weizen");
            });
        });
    }

    // Prepare an active category assigned to an overnight menu.
    private MenuCategory servingCategory(LocalDateTime now, ServingTimeWindow categoryWindow) {
        var menu = mock(Menu.class);
        when(menu.getId()).thenReturn(UUID.randomUUID());
        when(menu.getName()).thenReturn("Nachtkarte");
        when(menu.getServingTimeWindow()).thenReturn(window("22:00", "02:00"));

        var assignment = new MenuCategory(menu, category("Getränke"), 1, categoryWindow);

        // Mock MenuService's selection so these tests focus on assembling the guest menu.
        // Its start date anchors category windows to the correct day after midnight.
        when(menuService.findActiveMenu(now))
                .thenReturn(Optional.of(new MenuService.ServingMenu(menu, MENU_START_DATE)));
        when(assignments.findAllByMenuIdOrderByDisplayOrder(menu.getId())).thenReturn(List.of(assignment));
        return assignment;
    }

    private static Category category(String name) {
        var category = mock(Category.class);
        when(category.getId()).thenReturn(UUID.randomUUID());
        when(category.getDisplayName()).thenReturn(name);
        when(category.getLifecycleStatus()).thenReturn(LifecycleStatus.ACTIVE);
        return category;
    }

    private static ServingTimeWindow window(String start, String end) {
        return new ServingTimeWindow(LocalTime.parse(start), LocalTime.parse(end));
    }
}
