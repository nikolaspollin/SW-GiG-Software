package de.oth.swgigbackend.allergen.api;

import de.oth.swgigbackend.allergen.domain.Allergen;
import de.oth.swgigbackend.allergen.persistence.AllergenRepository;
import de.oth.swgigbackend.category.domain.Category;
import de.oth.swgigbackend.category.persistence.CategoryRepository;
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
import java.util.Set;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@WithManagerSession
class AllergenControllerTests {
    @Autowired MockMvc mvc;
    @Autowired JsonMapper json;
    @Autowired AllergenRepository allergens;
    @Autowired CategoryRepository categories;
    @Autowired ProductRepository products;

    @AfterEach
    void cleanUp() {
        products.deleteAll();
        categories.deleteAll();
        allergens.deleteAll();
    }

    // Create an allergen, list it after renaming it, and verify that deletion removes it.
    @Test
    void managesAllergenWithoutLifecycle() throws Exception {
        var response = mvc.perform(post("/allergens")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(new AllergenRequest("  Weizen  "))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("Weizen"))
                .andReturn();
        var allergen = json.readValue(response.getResponse().getContentAsString(), AllergenResponse.class);

        mvc.perform(put("/allergens/{id}", allergen.id())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(new AllergenRequest("Getreide (Weizen)"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("Getreide (Weizen)"));
        mvc.perform(get("/allergens"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].id").value(allergen.id().toString()))
                .andExpect(jsonPath("$[0].name").value("Getreide (Weizen)"));

        mvc.perform(delete("/allergens/{id}", allergen.id())).andExpect(status().isNoContent());
        mvc.perform(get("/allergens/{id}", allergen.id())).andExpect(status().isNotFound());
    }

    // Deleting an allergen in use returns a conflict and preserves the product assignment.
    @Test
    void rejectsDeletingAssignedAllergen() throws Exception {
        var allergen = allergens.save(new Allergen("Milch"));
        var category = categories.save(new Category("Getränke", "drinks", LifecycleStatus.ACTIVE));
        var product = new Product("Kakao", null, new BigDecimal("4.20"), LifecycleStatus.ACTIVE, true, category);
        product.setAllergens(Set.of(allergen));
        products.save(product);

        mvc.perform(delete("/allergens/{id}", allergen.getId()))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.detail").value("Dieses Allergen ist noch einem Produkt zugeordnet."));
        mvc.perform(get("/products/{id}", product.getId()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.allergens[0].name").value("Milch"));
    }

    // The allergen list for management is restricted to managers.
    @Test
    void restrictsAllergenManagementToManagers() throws Exception {
        mvc.perform(get("/allergens").with(user("service-test").roles("SERVICE")))
                .andExpect(status().isForbidden());
    }
}
