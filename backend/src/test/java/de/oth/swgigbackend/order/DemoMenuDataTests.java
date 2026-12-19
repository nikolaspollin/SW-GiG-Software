package de.oth.swgigbackend.order;

import com.jayway.jsonpath.JsonPath;
import de.oth.swgigbackend.product.persistence.ProductRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.DefaultApplicationArguments;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = "spring.datasource.url=jdbc:h2:mem:demo-data-tests;DB_CLOSE_DELAY=-1")
@AutoConfigureMockMvc
@ActiveProfiles({"cart-demo", "demo-data"})
class DemoMenuDataTests {
    @Autowired private MockMvc mvc;
    @Autowired private ProductRepository products;
    @Autowired private DemoMenuData demoMenuData;

    @Test
    void demoTableCanOrderTheSampleMenuEndToEnd() throws Exception {
        demoMenuData.run(new DefaultApplicationArguments());
        assertThat(products.count()).as("Seeding again adds nothing").isEqualTo(2);

        for (var product : products.findAll()) {
            mvc.perform(post("/order-drafts/current/items").header("Authorization", "Bearer demo-table-2")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"productId\":\"%s\",\"quantity\":1,\"note\":\"\",\"extras\":[]}"
                                    .formatted(product.getId())))
                    .andExpect(status().isCreated());
        }

        String cart = mvc.perform(get("/order-drafts/current").header("Authorization", "Bearer demo-table-2"))
                .andReturn().getResponse().getContentAsString();
        String order = mvc.perform(post("/orders").header("Authorization", "Bearer demo-table-2")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"submissionKey\":\"%s\",\"cartVersion\":\"%s\"}"
                                .formatted(UUID.randomUUID(), JsonPath.read(cart, "$.version"))))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.tableName").value("Tisch 2"))
                .andExpect(jsonPath("$.total").value(15.70))
                .andReturn().getResponse().getContentAsString();
        assertThat(JsonPath.<Integer>read(order, "$.items.length()")).isEqualTo(2);
    }
}
