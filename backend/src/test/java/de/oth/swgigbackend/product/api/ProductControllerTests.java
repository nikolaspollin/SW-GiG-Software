package de.oth.swgigbackend.product.api;

import de.oth.swgigbackend.allergen.domain.Allergen;
import de.oth.swgigbackend.allergen.persistence.AllergenRepository;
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
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.bind.MethodArgumentNotValidException;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsInAnyOrder;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@WithManagerSession
class ProductControllerTests {
    @Autowired MockMvc mvc;
    @Autowired JsonMapper json;
    @Autowired ProductRepository products;
    @Autowired CategoryRepository categories;
    @Autowired AllergenRepository allergens;

    @AfterEach
    void cleanUp() {
        products.deleteAll();
        categories.deleteAll();
        allergens.deleteAll();
    }

    // Read the newly created product by ID and alongside an existing product.
    @Test
    void createsAndReadsProduct() throws Exception {
        var category = categories.save(new Category("Getränke", "drinks", LifecycleStatus.ACTIVE));
        // Create already in database existing product.
        var existing = products.save(new Product("Espresso", null, new BigDecimal("2.40"),
                LifecycleStatus.ACTIVE, true, category));

        var milk = allergens.save(new Allergen("Milch"));
        var cinnamon = new ExtraDetails(null, "Zimt", new BigDecimal("0.40"), 1);
        var request = new ProductRequest("Cappuccino", null, new BigDecimal("3.25"),
                LifecycleStatus.DRAFT, true, category.getId(), Set.of(milk.getId()), List.of(cinnamon));

        var created = mvc.perform(post("/products")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(request)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").isNotEmpty())
                .andReturn();
        var productId = json.readValue(created.getResponse().getContentAsString(), ProductResponse.class).id();

        // Check the persisted price and category in a separate request.
        mvc.perform(get("/products/{id}", productId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(productId.toString()))
                .andExpect(jsonPath("$.name").value("Cappuccino"))
                .andExpect(jsonPath("$.price").value(3.25))
                .andExpect(jsonPath("$.category.id").value(category.getId().toString()))
                .andExpect(jsonPath("$.allergens[0].id").value(milk.getId().toString()))
                .andExpect(jsonPath("$.allergens[0].name").value("Milch"))
                .andExpect(jsonPath("$.extras[0].name").value("Zimt"));

        // The default page contains both products.
        mvc.perform(get("/products"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[*].id", containsInAnyOrder(existing.getId().toString(), productId.toString())))
                .andExpect(jsonPath("$.content[0].allergens[0].name").value("Milch"))
                .andExpect(jsonPath("$.content[1].allergens").isEmpty())
                .andExpect(jsonPath("$.page.number").value(0))
                .andExpect(jsonPath("$.page.size").value(20));
    }

    // Load the second page in name order and check the metadata for the whole list.
    @Test
    void listsProductPageWithMetadata() throws Exception {
        var category = categories.save(new Category("Getränke", "drinks", LifecycleStatus.ACTIVE));
        var tea = products.save(new Product("Tee", null, new BigDecimal("2.50"),
                LifecycleStatus.ACTIVE, true, category));
        products.save(new Product("Cappuccino", null, new BigDecimal("3.25"),
                LifecycleStatus.ACTIVE, true, category));

        // Page counts beginning at 0.
        // Products are ordered by name.
        mvc.perform(get("/products").param("page", "1").param("size", "1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content.length()").value(1))
                .andExpect(jsonPath("$.content[0].id").value(tea.getId().toString()))
                .andExpect(jsonPath("$.content[0].category.id").value(category.getId().toString()))
                .andExpect(jsonPath("$.page.number").value(1))
                .andExpect(jsonPath("$.page.size").value(1))
                .andExpect(jsonPath("$.page.totalElements").value(2))
                .andExpect(jsonPath("$.page.totalPages").value(2));
    }

    // Apply all requested filters before paging, with literal wildcards in the name search.
    @Test
    void filtersProductsBeforePaging() throws Exception {
        var category = categories.save(new Category("Getränke", "drinks", LifecycleStatus.ACTIVE));
        var price = new BigDecimal("3.25");
        products.saveAll(List.of(
                new Product("Kaffee 50% Bio", null, price, LifecycleStatus.ACTIVE, false, category),
                new Product("Kaffee 50% Klassisch", null, price, LifecycleStatus.ACTIVE, true, category),
                new Product("Kaffee 50% Reserve", null, price, LifecycleStatus.DRAFT, false, category),
                new Product("Kaffee 500 g", null, price, LifecycleStatus.ACTIVE, false, category)));

        mvc.perform(get("/products")
                        .param("name", "  kAfFeE 50%  ")
                        .param("lifecycleStatus", "ACTIVE")
                        .param("available", "false")
                        .param("size", "1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].name").value("Kaffee 50% Bio"))
                .andExpect(jsonPath("$.page.totalElements").value(1));

        mvc.perform(get("/products").param("available", "true"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].name").value("Kaffee 50% Klassisch"))
                .andExpect(jsonPath("$.page.totalElements").value(1));
    }

    // Signed-in staff can set availability. A full edit still requires the manager role.
    @ParameterizedTest
    @ValueSource(strings = {"SERVICE", "KITCHEN", "BAR"})
    void staffChangesAvailabilityOnly(String role) throws Exception {
        var category = categories.save(new Category("Getränke", "drinks", LifecycleStatus.ACTIVE));
        var product = products.save(new Product("Cappuccino", null, new BigDecimal("3.25"),
                LifecycleStatus.ACTIVE, true, category));
        var staffUser = user("staff-test").roles(role);

        mvc.perform(put("/products/{id}/availability", product.getId()).with(staffUser)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(new ProductRequest.Availability(false))))
                .andExpect(status().isNoContent());

        var fullEdit = new ProductRequest("Espresso", null, new BigDecimal("2.00"),
                LifecycleStatus.ACTIVE, true, category.getId(), null, null);
        mvc.perform(put("/products/{id}", product.getId()).with(staffUser)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(fullEdit)))
                .andExpect(status().isForbidden());

        // The saved availability changed without changing the product details.
        mvc.perform(get("/products/{id}", product.getId()).with(staffUser))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.available").value(false))
                .andExpect(jsonPath("$.name").value("Cappuccino"))
                .andExpect(jsonPath("$.price").value(3.25))
                .andExpect(jsonPath("$.category.id").value(category.getId().toString()));
    }

    // A valid UUID with no matching product yields a 404 problem response.
    @Test
    void returnsNotFoundForMissingProduct() throws Exception {
        mvc.perform(get("/products/{id}", UUID.randomUUID()))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.detail").value("Product not found"));
    }

    // Reject a price that would lose precision before any category lookup or database write.
    @Test
    void rejectsSubCentPrice() throws Exception {
        var request = new ProductRequest("Cappuccino", null, new BigDecimal("3.251"),
                LifecycleStatus.DRAFT, true, UUID.randomUUID(), null, null);

        mvc.perform(post("/products")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(request)))
                .andExpect(status().isBadRequest());
    }

    // PUT validates the required category before trying to load the product.
    @Test
    void rejectsUpdateWithoutCategory() throws Exception {
        var request = new ProductRequest("Cappuccino", null, new BigDecimal("3.25"),
                LifecycleStatus.DRAFT, true, null, null, null);

        var result = mvc.perform(put("/products/{id}", UUID.randomUUID())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(request)))
                .andExpect(status().isBadRequest())
                .andReturn();

        assertThat(result.getResolvedException())
                .isInstanceOfSatisfying(MethodArgumentNotValidException.class, exception ->
                        assertThat(exception.getBindingResult().getFieldError("categoryId")).isNotNull());
    }

    // A null allergen list keeps existing assignments. An empty list clears them.
    @Test
    void updatesAllergenAssignments() throws Exception {
        var product = saveProductWithMilkAllergen();
        var productId = product.getId();
        var categoryId = product.getCategory().getId();

        var updateWithoutAllergens = new ProductRequest(product.getName(), null, product.getPrice(),
                LifecycleStatus.ACTIVE, true, categoryId, null, null);
        mvc.perform(put("/products/{id}", productId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(updateWithoutAllergens)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.allergens[0].name").value("Milch"));

        var updateWithEmptyAllergens = new ProductRequest(product.getName(), null, product.getPrice(),
                LifecycleStatus.ACTIVE, true, categoryId, Set.of(), null);
        mvc.perform(put("/products/{id}", productId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(updateWithEmptyAllergens)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.allergens").isEmpty());

        // Check the persisted assignments in a separate request.
        mvc.perform(get("/products/{id}", productId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.allergens").isEmpty());
    }

    // An unknown allergen ID rejects the entire product update.
    @Test
    void rejectsUpdateWithUnknownAllergen() throws Exception {
        var product = saveProductWithMilkAllergen();
        var request = new ProductRequest("Espresso", null, product.getPrice(),
                LifecycleStatus.ACTIVE, true, product.getCategory().getId(), Set.of(UUID.randomUUID()), null);

        mvc.perform(put("/products/{id}", product.getId())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(request)))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.detail").value("Allergen not found"));

        // The rejected edit preserves both the product name and its allergen assignment.
        mvc.perform(get("/products/{id}", product.getId()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("Cappuccino"))
                .andExpect(jsonPath("$.allergens[0].name").value("Milch"));
    }

    // Product editing cannot take ownership of an inherited category extra.
    @Test
    void rejectsChangingCategoryExtraThroughProduct() throws Exception {
        var category = new Category("Getränke", "drinks", LifecycleStatus.ACTIVE);
        category.replaceExtras(List.of(new Extra.Values(null, "Zitrone", new BigDecimal("0.50"), 2)));
        categories.saveAndFlush(category);

        var product = products.save(new Product("Tee", null, new BigDecimal("2.50"),
                LifecycleStatus.ACTIVE, true, category));

        var extraId = category.getExtras().getFirst().values().id();
        var changed = new ExtraDetails(extraId, "Zitronenscheibe", BigDecimal.ZERO, 1);
        var request = new ProductRequest("Tee", null, product.getPrice(), LifecycleStatus.ACTIVE, true,
                category.getId(), null, List.of(changed));
        mvc.perform(put("/products/{id}", product.getId())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(request)))
                .andExpect(status().isConflict());

        mvc.perform(get("/products/{id}", product.getId()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.extras").isEmpty())
                .andExpect(jsonPath("$.category.extras[0].name").value("Zitrone"));
    }

    // Bean Validation applies to each extra in the request, including the per-serving limit.
    @Test
    void rejectsExtraWithInvalidQuantityLimit() throws Exception {
        var extra = new ExtraDetails(null, "Zimt", BigDecimal.ZERO, 0);
        var request = new ProductRequest("Cappuccino", null, new BigDecimal("3.25"),
                LifecycleStatus.DRAFT, true, UUID.randomUUID(), null, List.of(extra));

        mvc.perform(post("/products")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(request)))
                .andExpect(status().isBadRequest());
    }

    private Product saveProductWithMilkAllergen() {
        var category = categories.save(new Category("Getränke", "drinks", LifecycleStatus.ACTIVE));
        var milk = allergens.save(new Allergen("Milch"));

        var product = new Product("Cappuccino", null, new BigDecimal("3.25"),
                LifecycleStatus.ACTIVE, true, category);
        product.setAllergens(Set.of(milk));

        return products.save(product);
    }
}
