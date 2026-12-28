package de.oth.swgigbackend.menu.api;

import de.oth.swgigbackend.category.domain.Category;
import de.oth.swgigbackend.category.persistence.CategoryRepository;
import de.oth.swgigbackend.menu.api.dto.MenuCategoryRequest;
import de.oth.swgigbackend.menu.api.dto.MenuCategoryUpdateRequest;
import de.oth.swgigbackend.menu.domain.FixedDateServingDays;
import de.oth.swgigbackend.menu.domain.LifecycleStatus;
import de.oth.swgigbackend.menu.domain.Menu;
import de.oth.swgigbackend.menu.domain.RegularServingDays;
import de.oth.swgigbackend.menu.domain.ServingTimeWindow;
import de.oth.swgigbackend.menu.persistence.MenuCategoryRepository;
import de.oth.swgigbackend.menu.persistence.MenuRepository;
import de.oth.swgigbackend.security.WithManagerSession;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import tools.jackson.databind.json.JsonMapper;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@WithManagerSession
class MenuCategoryControllerTests {
    private static final String COLLECTION = "/menus/{menuId}/categories";
    private static final String ASSIGNMENT = COLLECTION + "/{assignmentId}";
    private static final String CATEGORY_MENUS = "/categories/{categoryId}/menus";

    @Autowired MockMvc mvc;
    @Autowired JsonMapper json;
    @Autowired MenuRepository menus;
    @Autowired CategoryRepository categories;
    @Autowired MenuCategoryRepository assignments;

    @AfterEach
    void cleanUp() {
        assignments.deleteAll();
        menus.deleteAll();
        categories.deleteAll();
    }

    // Walkthrough of the basic menu category interfaces
    // Follow-up requests verify that the IDs, sort order and optional window survive persistence.
    @Test
    void addsListsEditsAndRemovesAssignments() throws Exception {
        var menu = saveMenu("Abendkarte");
        var drinks = saveCategory("drinks");
        var desserts = saveCategory("desserts");
        var window = window("00:30", "01:30");
        var body = List.of(new MenuCategoryRequest(desserts.getId(), 10, null),
                new MenuCategoryRequest(drinks.getId(), 1, window));

        // Assign categories to menu via POST request
        var response = mvc.perform(post(COLLECTION, menu.getId()).contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(body)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.length()").value(2))
                .andExpect(jsonPath("$[0].category.id").value(drinks.getId().toString()))
                .andExpect(jsonPath("$[1].category.internalName").value("desserts"))
                .andReturn().getResponse().getContentAsString();
        var assignmentId = UUID.fromString(json.readTree(response).get(0).get("id").asString());

        // Fetch all created assignments and check if creation was successful
        mvc.perform(get(COLLECTION, menu.getId()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].id").value(assignmentId.toString()))
                .andExpect(jsonPath("$[0].displayOrder").value(1))
                .andExpect(jsonPath("$[0].servingTimeWindow.startTime").value("00:30:00"))
                .andExpect(jsonPath("$[1].displayOrder").value(10))
                .andExpect(jsonPath("$[1].servingTimeWindow").value(nullValue()));

        // Update drinks category
        // Create display order conflict with dessert category
        // Retry with non-conflicting display order value should be successful
        mvc.perform(put(ASSIGNMENT, menu.getId(), assignmentId).contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(new MenuCategoryUpdateRequest(10, null))))
                .andExpect(status().isConflict());
        mvc.perform(put(ASSIGNMENT, menu.getId(), assignmentId).contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(new MenuCategoryUpdateRequest(12, null))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.category.id").value(drinks.getId().toString()))
                .andExpect(jsonPath("$.displayOrder").value(12));

        // Check if update has been propagated to the database
        mvc.perform(get(COLLECTION, menu.getId()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].displayOrder").value(10))
                .andExpect(jsonPath("$[1].id").value(assignmentId.toString()))
                .andExpect(jsonPath("$[1].displayOrder").value(12))
                .andExpect(jsonPath("$[1].servingTimeWindow").value(nullValue()));

        // Delete drinks category assignment
        mvc.perform(delete(ASSIGNMENT, menu.getId(), assignmentId)).andExpect(status().isNoContent());
        mvc.perform(get(COLLECTION, menu.getId()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].displayOrder").value(10));
        // Drinks shouldn't have a linked menu anymore
        mvc.perform(get(CATEGORY_MENUS, drinks.getId()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(0));
    }

    // A category can be used in multiple menus. Archiving either entity preserves those links.
    @Test
    void listsRelatedMenusAndRetainsArchivedAssignments() throws Exception {
        var archivedMenu = saveMenu("Abendkarte");
        var editableMenu = menus.save(new Menu("Nachtkarte", LifecycleStatus.DRAFT,
                new FixedDateServingDays(Set.of(LocalDate.of(2026, 12, 24))), window("18:00", "02:00")));
        var drinks = saveCategory("drinks");
        var archivedAssignmentId = addAssignment(archivedMenu, drinks);
        var editableAssignmentId = addAssignment(editableMenu, drinks);

        // A valid assignment ID from another menu cannot be used to delete a link here.
        mvc.perform(delete(ASSIGNMENT, editableMenu.getId(), archivedAssignmentId))
                .andExpect(status().isNotFound());

        // Deleting menu & category doesn't remove the assignment between them
        mvc.perform(delete("/menus/{menuId}", archivedMenu.getId())).andExpect(status().isNoContent());
        mvc.perform(delete("/categories/{categoryId}", drinks.getId())).andExpect(status().isNoContent());
        mvc.perform(get(CATEGORY_MENUS, drinks.getId()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(2))
                .andExpect(jsonPath("$[0].id").value(archivedMenu.getId().toString()))
                .andExpect(jsonPath("$[0].lifecycleStatus").value("ARCHIVED"))
                .andExpect(jsonPath("$[1].name").value("Nachtkarte"))
                .andExpect(jsonPath("$[0].servingDays.regularDays[0]").value("MONDAY"))
                .andExpect(jsonPath("$[1].servingDays.fixedDates[0]").value("2026-12-24"));
        mvc.perform(get(COLLECTION, archivedMenu.getId()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].id").value(archivedAssignmentId.toString()))
                .andExpect(jsonPath("$[0].category.lifecycleStatus").value("ARCHIVED"));

        // Deleting assignment from an archived menu is not allowed
        mvc.perform(delete(ASSIGNMENT, archivedMenu.getId(), archivedAssignmentId))
                .andExpect(status().isConflict());
        // Regular menu still works
        mvc.perform(delete(ASSIGNMENT, editableMenu.getId(), editableAssignmentId))
                .andExpect(status().isNoContent());
        // Can't add archived category to a menu
        mvc.perform(post(COLLECTION, editableMenu.getId()).contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(List.of(new MenuCategoryRequest(drinks.getId(), 1, null)))))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.detail").value("Archived categories cannot be added to a menu"));
    }

    // The first assignment is valid, but the second ends after the menu's serving window.
    // Expect HTTP 409 and verify that neither assignment was saved.
    @Test
    void rejectsBatchOnWindowConflict() throws Exception {
        var menu = saveMenu("Abendkarte");
        var drinks = saveCategory("drinks");
        var desserts = saveCategory("desserts");
        // Create conflicting category time window
        var body = List.of(new MenuCategoryRequest(drinks.getId(), 1, null),
                new MenuCategoryRequest(desserts.getId(), 2, window("01:00", "03:00")));

        // Assigning categories creates conflict
        mvc.perform(post(COLLECTION, menu.getId()).contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(body)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.detail").value("Category serving time window must be within the menu serving time window"));
        // Categories must not be assigned to the menu
        mvc.perform(get(COLLECTION, menu.getId()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(0));
    }

    // Validation applies to the array and to each entry, including an optional window's components.
    @ParameterizedTest
    @ValueSource(strings = {
            "[]",
            "[null]",
            "[{\"displayOrder\":1}]",
            "[{\"categoryId\":\"00000000-0000-0000-0000-000000000001\",\"displayOrder\":0}]",
            "[{\"categoryId\":\"00000000-0000-0000-0000-000000000001\",\"displayOrder\":1,\"servingTimeWindow\":{\"startTime\":\"19:00\"}}]"
    })
    void rejectsInvalidBatch(String body) throws Exception {
        mvc.perform(post(COLLECTION, UUID.randomUUID()).contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isBadRequest());
    }

    // Assign category to menu and return menuCategory uuid
    private UUID addAssignment(Menu menu, Category category) throws Exception {
        var response = mvc.perform(post(COLLECTION, menu.getId()).contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(List.of(new MenuCategoryRequest(category.getId(), 1, null)))))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return UUID.fromString(json.readTree(response).get(0).get("id").asString());
    }

    private Menu saveMenu(String name) {
        return menus.save(new Menu(name, LifecycleStatus.DRAFT,
                new RegularServingDays(Set.of(DayOfWeek.MONDAY)), window("18:00", "02:00")));
    }

    private Category saveCategory(String internalName) {
        return categories.save(new Category(internalName, internalName, LifecycleStatus.ACTIVE));
    }

    private static ServingTimeWindow window(String start, String end) {
        return new ServingTimeWindow(LocalTime.parse(start), LocalTime.parse(end));
    }
}
