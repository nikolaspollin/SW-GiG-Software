package de.oth.swgigbackend.menu.api;

import de.oth.swgigbackend.category.domain.Category;
import de.oth.swgigbackend.category.persistence.CategoryRepository;
import de.oth.swgigbackend.menu.domain.LifecycleStatus;
import de.oth.swgigbackend.menu.domain.Menu;
import de.oth.swgigbackend.menu.domain.MenuCategory;
import de.oth.swgigbackend.menu.domain.RegularServingDays;
import de.oth.swgigbackend.menu.domain.ServingTimeWindow;
import de.oth.swgigbackend.menu.persistence.MenuCategoryRepository;
import de.oth.swgigbackend.menu.persistence.MenuRepository;
import de.oth.swgigbackend.product.domain.Product;
import de.oth.swgigbackend.product.persistence.ProductRepository;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.DayOfWeek;
import java.time.LocalTime;
import java.util.EnumSet;
import java.util.List;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class GuestMenuControllerTests {
    @Autowired MockMvc mvc;
    @Autowired MenuRepository menus;
    @Autowired CategoryRepository categories;
    @Autowired MenuCategoryRepository assignments;
    @Autowired ProductRepository products;
    @Autowired EntityManager entityManager;

    // A guest paging through a previous menu is sent to the start of the current menu.
    @Test
    void showsTheFirstPageAfterTheMenuChanges() throws Exception {
        var fullDay = new ServingTimeWindow(LocalTime.MIDNIGHT, LocalTime.MIDNIGHT);
        var previousMenu = menus.save(new Menu("Vorherige Karte", LifecycleStatus.ARCHIVED,
                new RegularServingDays(EnumSet.allOf(DayOfWeek.class)), fullDay));
        var currentMenu = menus.save(new Menu("Tageskarte", LifecycleStatus.ACTIVE,
                new RegularServingDays(EnumSet.allOf(DayOfWeek.class)), fullDay));

        var drinks = categories.save(new Category("Getränke", "guest-drinks", LifecycleStatus.ACTIVE));
        var desserts = categories.save(new Category("Desserts", "guest-desserts", LifecycleStatus.ACTIVE));
        var draft = categories.save(new Category("Entwurf", "guest-draft", LifecycleStatus.DRAFT));
        var archived = categories.save(new Category("Archiv", "guest-archive", LifecycleStatus.ARCHIVED));

        // Put hidden categories ahead of the visible ones to check filtering before paging.
        assignments.saveAll(List.of(
                new MenuCategory(currentMenu, desserts, 4, null),
                new MenuCategory(currentMenu, archived, 2, null),
                new MenuCategory(currentMenu, drinks, 3, null),
                new MenuCategory(currentMenu, draft, 1, null)));

        products.saveAllAndFlush(List.of(
                new Product("Mineralwasser", null, new BigDecimal("2.50"), LifecycleStatus.ACTIVE, false, drinks),
                new Product("Entwurfslimonade", null, new BigDecimal("3.00"), LifecycleStatus.DRAFT, true, drinks),
                new Product("Apfelkuchen", null, new BigDecimal("4.25"), LifecycleStatus.ACTIVE, true, desserts)));

        // Start each request with a fresh view of the persisted menu.
        entityManager.clear();

        // The current menu ID allows the guest to continue to the next category.
        mvc.perform(get("/guest/menu")
                        .param("page", "1")
                        .param("size", "1")
                        .param("expectedMenuId", currentMenu.getId().toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.menu.id").value(currentMenu.getId().toString()))
                .andExpect(jsonPath("$.page.number").value(1))
                .andExpect(jsonPath("$.page.totalElements").value(2))
                .andExpect(jsonPath("$.page.totalPages").value(2))
                .andExpect(jsonPath("$.categories.length()").value(1))
                .andExpect(jsonPath("$.categories[0].id").value(desserts.getId().toString()));

        entityManager.clear();

        // A stale menu ID resets paging. Sold-out products stay visible, and product drafts are hidden.
        mvc.perform(get("/guest/menu")
                        .param("page", "1")
                        .param("size", "1")
                        .param("expectedMenuId", previousMenu.getId().toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.menu.id").value(currentMenu.getId().toString()))
                .andExpect(jsonPath("$.page.number").value(0))
                .andExpect(jsonPath("$.categories.length()").value(1))
                .andExpect(jsonPath("$.categories[0].id").value(drinks.getId().toString()))
                .andExpect(jsonPath("$.categories[0].products.length()").value(1))
                .andExpect(jsonPath("$.categories[0].products[0].name").value("Mineralwasser"))
                .andExpect(jsonPath("$.categories[0].products[0].available").value(false));

        mvc.perform(get("/menus")).andExpect(status().isUnauthorized());
    }
}
