package de.oth.swgigbackend.category.api;

import de.oth.swgigbackend.category.domain.Category;
import de.oth.swgigbackend.category.persistence.CategoryRepository;
import de.oth.swgigbackend.extra.api.ExtraDetails;
import de.oth.swgigbackend.extra.domain.Extra;
import de.oth.swgigbackend.menu.domain.LifecycleStatus;
import de.oth.swgigbackend.product.domain.Product;
import de.oth.swgigbackend.product.persistence.ProductRepository;
import de.oth.swgigbackend.security.WithManagerSession;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

// HTTP integration tests cover request mapping, validation and response contracts.
// MockMvc uses controller-relative paths; the servlet container adds the /api context path.
@SpringBootTest
@AutoConfigureMockMvc
@WithManagerSession
class CategoryControllerTests {
    @Autowired MockMvc mvc;
    @Autowired JsonMapper json;
    @Autowired CategoryRepository categories;
    @Autowired ProductRepository products;

    @AfterEach
    void cleanUp() {
        products.deleteAll();
        categories.deleteAll();
    }

    // POST accepts the DTO and exposes the saved category through the list endpoint.
    @Test
    void createsAndListsCategory() throws Exception {
        var lemon = new ExtraDetails(null, "Zitrone", new BigDecimal("0.50"), 2);
        var request = new CategoryRequest("Getränke", "drinks", LifecycleStatus.DRAFT, List.of(lemon));

        mvc.perform(post("/categories").contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(request)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").isNotEmpty())
                .andExpect(jsonPath("$.displayName").value("Getränke"))
                .andExpect(jsonPath("$.internalName").value("drinks"))
                .andExpect(jsonPath("$.lifecycleStatus").value("DRAFT"))
                .andExpect(jsonPath("$.extras[0].id").isNotEmpty());

        mvc.perform(get("/categories"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].internalName").value("drinks"))
                .andExpect(jsonPath("$[0].extras[0].name").value("Zitrone"));
    }

    // The category filter returns a compact overview, including archived products.
    @Test
    void listsProductsOfRequestedCategory() throws Exception {
        var drinks = save("drinks", LifecycleStatus.ACTIVE);
        var desserts = save("desserts", LifecycleStatus.ACTIVE);

        var coffee = products.save(new Product("Cappuccino", null, new BigDecimal("3.25"),
                LifecycleStatus.ARCHIVED, true, drinks));
        products.save(new Product("Tiramisu", null, new BigDecimal("4.50"),
                LifecycleStatus.ACTIVE, true, desserts));

        mvc.perform(get("/categories/{id}/products", drinks.getId()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].id").value(coffee.getId().toString()))
                .andExpect(jsonPath("$[0].name").value("Cappuccino"))
                .andExpect(jsonPath("$[0].lifecycleStatus").value("ARCHIVED"))
                .andExpect(jsonPath("$[0].category").doesNotHaveJsonPath());
    }

    // An existing category without any products returns an empty list.
    @Test
    void listsNoProductsForEmptyCategory() throws Exception {
        var category = save("empty", LifecycleStatus.DRAFT);

        mvc.perform(get("/categories/{id}/products", category.getId()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(0));
    }

    // Follow-up GETs verify that PUT and DELETE really commit changes, including archiving.
    @Test
    void updatesAndArchivesCategory() throws Exception {
        var category = save("drinks", LifecycleStatus.DRAFT);
        var request = new CategoryRequest("Kalte Getränke", "cold-drinks", LifecycleStatus.ACTIVE, null);

        mvc.perform(put("/categories/{id}", category.getId()).contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(request)))
                .andExpect(status().isOk());

        mvc.perform(get("/categories/{id}", category.getId()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.displayName").value("Kalte Getränke"))
                .andExpect(jsonPath("$.internalName").value("cold-drinks"))
                .andExpect(jsonPath("$.lifecycleStatus").value("ACTIVE"));

        mvc.perform(delete("/categories/{id}", category.getId()))
                .andExpect(status().isNoContent());

        mvc.perform(get("/categories/{id}", category.getId()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.lifecycleStatus").value("ARCHIVED"));
    }

    // A cart can keep referencing an edited extra. Clearing the list removes it from future orders.
    @Test
    void editsAndRemovesCategoryExtra() throws Exception {
        var category = new Category("Getränke", "drinks", LifecycleStatus.ACTIVE);
        category.replaceExtras(List.of(new Extra.Values(null, "Zitrone", new BigDecimal("0.50"), 2)));
        categories.saveAndFlush(category);

        var extraId = category.getExtras().getFirst().values().id();
        var lemon = new ExtraDetails(extraId, "Zitronenscheibe", new BigDecimal("0.75"), 1);
        var edit = new CategoryRequest("Getränke", "drinks", LifecycleStatus.ACTIVE, List.of(lemon));
        mvc.perform(put("/categories/{id}", category.getId())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(edit)))
                .andExpect(status().isOk());

        mvc.perform(get("/categories/{id}", category.getId()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.extras[0].id").value(extraId.toString()))
                .andExpect(jsonPath("$.extras[0].surcharge").value(0.75));

        var clear = new CategoryRequest("Getränke", "drinks", LifecycleStatus.ACTIVE, List.of());
        mvc.perform(put("/categories/{id}", category.getId())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(clear)))
                .andExpect(status().isOk());

        mvc.perform(get("/categories/{id}", category.getId()))
                .andExpect(jsonPath("$.extras").isEmpty());
    }

    // A representative invalid field must be rejected by Bean Validation on POST and PUT.
    @Test
    void rejectsInvalidRequest() throws Exception {
        var body = json.writeValueAsString(new CategoryRequest("   ", "drinks", LifecycleStatus.DRAFT, null));

        mvc.perform(post("/categories").contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isBadRequest());
        mvc.perform(put("/categories/{id}", UUID.randomUUID()).contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isBadRequest());
    }

    // Translate the service's missing-category exception into an HTTP 404 problem response.
    @Test
    void returnsNotFoundForMissingCategory() throws Exception {
        var missingId = UUID.randomUUID();

        mvc.perform(get("/categories/{id}", missingId))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.detail").value("Category not found"));
        mvc.perform(get("/categories/{id}/products", missingId))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.detail").value("Category not found"));
    }

    // Translate a name conflict into HTTP 409
    // Archived categories still reserve their names.
    @Test
    void returnsConflictForDuplicateInternalName() throws Exception {
        save("drinks", LifecycleStatus.ARCHIVED);
        var request = new CategoryRequest("Andere Anzeige", "drinks", LifecycleStatus.DRAFT, null);

        mvc.perform(post("/categories").contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(request)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.detail").value("Category internal name already exists"));
    }

    private Category save(String internalName, LifecycleStatus status) {
        return categories.saveAndFlush(new Category("Getränke", internalName, status));
    }
}
