package de.oth.swgigbackend.product.api;

import de.oth.swgigbackend.category.domain.Category;
import de.oth.swgigbackend.category.persistence.CategoryRepository;
import de.oth.swgigbackend.menu.domain.LifecycleStatus;
import de.oth.swgigbackend.product.domain.Product;
import de.oth.swgigbackend.product.persistence.ProductRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.bind.MethodArgumentNotValidException;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsInAnyOrder;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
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

        // The list must contain both products regardless of their order.
        mvc.perform(get("/products"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[*].id", containsInAnyOrder(existing.getId().toString(), productId.toString())));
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