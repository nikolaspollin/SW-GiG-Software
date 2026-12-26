package de.oth.swgigbackend.cart;

import com.jayway.jsonpath.JsonPath;
import de.oth.swgigbackend.product.persistence.ProductRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** The cart start time is captured for the report (US33) and starts fresh for the next cart. */
@SpringBootTest(properties = "spring.datasource.url=jdbc:h2:mem:cart-start-tests;DB_CLOSE_DELAY=-1")
@AutoConfigureMockMvc
@ActiveProfiles({"cart-demo", "demo-data"})
class CartStartTimeTests {
    private static final UUID TABLE_ONE = new UUID(0, 1);

    @Autowired private MockMvc mvc;
    @Autowired private OrderDraftRepository drafts;
    @Autowired private ProductRepository products;
    @Autowired private TransactionTemplate transaction;

    @BeforeEach
    void setUp() {
        drafts.deleteAll();
    }

    @Test
    void resetsTheCartStartAfterCheckoutOrRemovingTheLastItem() throws Exception {
        var pasta = products.findAll().stream().filter(product -> product.getName().equals("Pasta"))
                .findFirst().orElseThrow();

        String added = mvc.perform(post("/order-drafts/current/items")
                        .header("Authorization", "Bearer demo-table-1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(itemBody(pasta.getId())))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        String firstVersion = JsonPath.read(added, "$.version");
        assertThat(startOfCurrentCart()).isNotNull();

        mvc.perform(post("/orders").header("Authorization", "Bearer demo-table-1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"submissionKey\":\"%s\",\"cartVersion\":\"%s\"}"
                                .formatted(UUID.randomUUID(), firstVersion)))
                .andExpect(status().isCreated());
        assertThat(startOfCurrentCart()).isNull();
        assertThat(cartItems()).isZero();

        String nextCart = mvc.perform(post("/order-drafts/current/items")
                        .header("Authorization", "Bearer demo-table-1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(itemBody(pasta.getId())))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        assertThat(startOfCurrentCart()).isNotNull();

        String itemId = JsonPath.read(nextCart, "$.items[0].id");
        mvc.perform(delete("/order-drafts/current/items/{id}", itemId)
                        .header("Authorization", "Bearer demo-table-1"))
                .andExpect(status().isOk());
        assertThat(startOfCurrentCart()).isNull();
    }

    private Instant startOfCurrentCart() {
        return transaction.execute(_ -> drafts.findBySessionId(TABLE_ONE).orElseThrow().createdAt);
    }

    private int cartItems() {
        return transaction.execute(_ -> drafts.findBySessionId(TABLE_ONE).orElseThrow().items.size());
    }

    private static String itemBody(UUID productId) {
        return "{\"productId\":\"%s\",\"quantity\":1,\"note\":\"\",\"extras\":[]}".formatted(productId);
    }
}
