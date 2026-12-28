package de.oth.swgigbackend.product.api;

import de.oth.swgigbackend.category.domain.Category;
import de.oth.swgigbackend.category.persistence.CategoryRepository;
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

    @AfterEach
    void cleanUp() {
        products.deleteAll();
        categories.deleteAll();
    }

    // Read the newly created product by ID and alongside an existing product.
    @Test
    void createsAndReadsProduct() throws Exception {
        var category = categories.save(new Category("Getränke", "drinks", LifecycleStatus.ACTIVE));
        // Create already in database existing product.
        var existing = products.save(new Product("Espresso", null, new BigDecimal("2.40"),
                LifecycleStatus.ACTIVE, true, category));

        var request = new ProductRequest("Cappuccino", null, new BigDecimal("3.25"),
                LifecycleStatus.DRAFT, true, category.getId());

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
                .andExpect(jsonPath("$.category.id").value(category.getId().toString()));

        // The default page contains both products.
        mvc.perform(get("/products"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[*].id", containsInAnyOrder(existing.getId().toString(), productId.toString())))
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
                LifecycleStatus.ACTIVE, true, category.getId());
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
                LifecycleStatus.DRAFT, true, UUID.randomUUID());

        mvc.perform(post("/products")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(request)))
                .andExpect(status().isBadRequest());
    }

    // PUT validates the required category before trying to load the product.
    @Test
    void rejectsUpdateWithoutCategory() throws Exception {
        var request = new ProductRequest("Cappuccino", null, new BigDecimal("3.25"),
                LifecycleStatus.DRAFT, true, null);

        var result = mvc.perform(put("/products/{id}", UUID.randomUUID())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(request)))
                .andExpect(status().isBadRequest())
                .andReturn();

        assertThat(result.getResolvedException())
                .isInstanceOfSatisfying(MethodArgumentNotValidException.class, exception ->
                        assertThat(exception.getBindingResult().getFieldError("categoryId")).isNotNull());
    }
}
