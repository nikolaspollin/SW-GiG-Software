package de.oth.swgigbackend.cart;

import com.jayway.jsonpath.JsonPath;
import de.oth.swgigbackend.allergen.api.AllergenResponse;
import de.oth.swgigbackend.menu.application.GuestMenuService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("cart-demo")
class CartIntegrationTests {
    private static final String ROOT = "/order-drafts";
    private static final String TABLE_ONE = "Bearer demo-table-1";
    private static final String TABLE_TWO = "Bearer demo-table-2";
    private static final UUID PASTA = UUID.fromString("10000000-0000-0000-0000-000000000001");
    private static final UUID WATER = UUID.fromString("10000000-0000-0000-0000-000000000002");
    private static final UUID CHEESE = UUID.fromString("20000000-0000-0000-0000-000000000001");
    private static final UUID WHEAT = UUID.fromString("30000000-0000-0000-0000-000000000001");

    @Autowired
    MockMvc mvc;

    @Autowired
    OrderDraftRepository drafts;

    @MockitoBean
    CartCatalog catalog;

    @MockitoBean
    GuestMenuService guestMenuService;

    private CartCatalog.Product pasta;

    @BeforeEach
    void setUp() {
        drafts.deleteAll();

        var cheese = new CartCatalog.Extra(CHEESE, "Parmesan", new BigDecimal("1.50"), 2);
        pasta = new CartCatalog.Product(PASTA, "Pasta", new BigDecimal("12.50"), true, true,
                Map.of(CHEESE, cheese), List.of(new AllergenResponse(WHEAT, "Wheat")));
        var water = new CartCatalog.Product(WATER, "Water", new BigDecimal("3.20"), true, true,
                Map.of(), List.of());
        when(catalog.products()).thenReturn(List.of(pasta, water));
        when(guestMenuService.isOnCurrentMenu(any())).thenReturn(true);
    }

    @Test
    void emptyCartIsNotStoredAndCannotBeValidated() throws Exception {
        mvc.perform(get(ROOT + "/current").header("Authorization", TABLE_ONE))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.items").isEmpty())
                .andExpect(jsonPath("$.canSubmit").value(false));

        validateCart().andExpect(status().isUnprocessableEntity());
        assertThat(drafts.count()).isZero();
    }

    @Test
    void addUpdateAndRemoveItemUsingServerPrices() throws Exception {
        String body = addPasta(2, 2)
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.items[0].unitPrice").value(15.50))
                .andExpect(jsonPath("$.total").value(31.00))
                .andExpect(jsonPath("$.canSubmit").value(true))
                .andReturn().getResponse().getContentAsString();
        String itemId = JsonPath.read(body, "$.items[0].id");

        mvc.perform(get(ROOT + "/current").header("Authorization", TABLE_ONE))
                .andExpect(jsonPath("$.items[0].note").value("No salt"))
                .andExpect(jsonPath("$.items[0].allergens[0].id").value(WHEAT.toString()))
                .andExpect(jsonPath("$.items[0].allergens[0].name").value("Wheat"))
                .andExpect(jsonPath("$.total").value(31.00));

        mvc.perform(put(ROOT + "/current/items/" + itemId)
                        .header("Authorization", TABLE_ONE)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(input(PASTA, 3, "", "[]")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.total").value(37.50))
                .andExpect(jsonPath("$.items[0].extras").isEmpty());
        validateCart().andExpect(status().isOk());

        mvc.perform(delete(ROOT + "/current/items/" + itemId).header("Authorization", TABLE_ONE))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items").isEmpty())
                .andExpect(jsonPath("$.total").value(0))
                .andExpect(jsonPath("$.canSubmit").value(false));
        validateCart().andExpect(status().isUnprocessableEntity());
    }

    @Test
    void guestsCannotAddProductsOutsideTheCurrentMenu() throws Exception {
        when(guestMenuService.isOnCurrentMenu(PASTA)).thenReturn(false);

        addPasta(1, 1).andExpect(status().isUnprocessableEntity());
        assertThat(drafts.count()).isZero();
    }

    @Test
    void guestsCannotReadOrChangeAnotherTablesCart() throws Exception {
        String body = addPasta(1, 1).andReturn().getResponse().getContentAsString();
        String itemId = JsonPath.read(body, "$.items[0].id");
        String draftId = JsonPath.read(body, "$.id");

        mvc.perform(get(ROOT + "/current").header("Authorization", TABLE_TWO))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items").isEmpty());
        mvc.perform(delete(ROOT + "/current/items/" + itemId).header("Authorization", TABLE_TWO))
                .andExpect(status().isNotFound());
        mvc.perform(put(ROOT + "/current/items/" + itemId)
                        .header("Authorization", TABLE_TWO)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(input(PASTA, 1, "", "[]")))
                .andExpect(status().isNotFound());
        mvc.perform(get(ROOT + "/" + draftId).header("Authorization", TABLE_TWO))
                .andExpect(status().isNotFound());

        validateCart().andExpect(jsonPath("$.items.length()").value(1));
    }

    @Test
    void rejectsMissingInvalidAndClosedSessionAccess() throws Exception {
        mvc.perform(get(ROOT + "/current")).andExpect(status().isUnauthorized());
        for (String authorization : List.of("Basic abc", "Bearer ", "Bearer revoked-token")) {
            mvc.perform(get(ROOT + "/current").header("Authorization", authorization))
                    .andExpect(status().isUnauthorized());
        }

        mvc.perform(post(ROOT + "/current/items")
                        .header("Authorization", "Bearer demo-closed-table")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(input(PASTA, 1, "", "[]")))
                .andExpect(status().isConflict());
        assertThat(drafts.count()).isZero();
    }

    @ParameterizedTest
    @ValueSource(ints = {0, -1, 100})
    void rejectsQuantitiesOutOfRange(int quantity) throws Exception {
        postItem(input(PASTA, quantity, "", "[]")).andExpect(status().isBadRequest());
        assertThat(drafts.count()).isZero();
    }

    @Test
    void rejectsMalformedInput() throws Exception {
        postItem(input(PASTA, 1, "", "[]").replace("\"quantity\":1", "\"quantity\":1.5"))
                .andExpect(status().isBadRequest());
        postItem(input(PASTA, 1, "x".repeat(501), "[]")).andExpect(status().isBadRequest());
        postItem(input(PASTA, 1, "", "null")).andExpect(status().isBadRequest());
        postItem(input(PASTA, 1, "", "[null]")).andExpect(status().isBadRequest());
        postItem("{\"productId\":\"invalid\",\"quantity\":1,\"extras\":[]}").andExpect(status().isBadRequest());
        postItem(input(PASTA, 1, "", extras(0))).andExpect(status().isBadRequest());
        postItem(input(PASTA, 1, "", extras(100))).andExpect(status().isBadRequest());

        assertThat(drafts.count()).isZero();
    }

    @Test
    void rejectsUnknownDuplicateAndExcessiveExtras() throws Exception {
        String extra = "{\"extraId\":\"%s\",\"quantity\":1}".formatted(CHEESE);

        postItem(input(WATER, 1, "", extras(1))).andExpect(status().isUnprocessableEntity());
        addPasta(1, 3).andExpect(status().isUnprocessableEntity());
        postItem(input(PASTA, 1, "", "[" + extra + "," + extra + "]")).andExpect(status().isUnprocessableEntity());
        postItem(input(UUID.randomUUID(), 1, "", "[]")).andExpect(status().isUnprocessableEntity());

        assertThat(drafts.count()).isZero();
    }

    @Test
    void failedUpdateKeepsTheSavedItem() throws Exception {
        String body = addPasta(2, 1).andReturn().getResponse().getContentAsString();
        String itemId = JsonPath.read(body, "$.items[0].id");

        mvc.perform(put(ROOT + "/current/items/" + itemId)
                        .header("Authorization", TABLE_ONE)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(input(PASTA, 5, "", extras(3))))
                .andExpect(status().isUnprocessableEntity());

        validateCart()
                .andExpect(jsonPath("$.items[0].quantity").value(2))
                .andExpect(jsonPath("$.total").value(28));
    }

    @Test
    void usesCurrentPricesAndFlagsItemsThatBecomeUnavailable() throws Exception {
        String body = addPasta(2, 1).andReturn().getResponse().getContentAsString();
        String itemId = JsonPath.read(body, "$.items[0].id");

        menuContains(new CartCatalog.Product(PASTA, "Pasta", new BigDecimal("13.00"), true, true,
                pasta.extras(), pasta.allergens()));
        validateCart()
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.total").value(29));

        menuContains(new CartCatalog.Product(PASTA, "Pasta", pasta.price(), true, false,
                pasta.extras(), pasta.allergens()));
        mvc.perform(get(ROOT + "/current").header("Authorization", TABLE_ONE))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.canSubmit").value(false))
                .andExpect(jsonPath("$.total").doesNotExist())
                .andExpect(jsonPath("$.items[0].errors").isNotEmpty());
        validateCart().andExpect(status().isUnprocessableEntity());

        mvc.perform(delete(ROOT + "/current/items/" + itemId).header("Authorization", TABLE_ONE))
                .andExpect(status().isOk());
    }

    @Test
    void removedExtraOrProductInvalidatesTheCart() throws Exception {
        addPasta(1, 1);

        menuContains(new CartCatalog.Product(PASTA, "Pasta", pasta.price(), true, true, Map.of(), List.of()));
        validateCart().andExpect(status().isUnprocessableEntity());

        when(catalog.products()).thenReturn(List.of());
        validateCart().andExpect(status().isUnprocessableEntity());
    }

    @Test
    void inactiveAndSoldOutProductsCannotBeAdded() throws Exception {
        for (boolean active : List.of(false, true)) {
            menuContains(new CartCatalog.Product(PASTA, "Pasta", pasta.price(), active, false, Map.of(), List.of()));
            postItem(input(PASTA, 1, "", "[]")).andExpect(status().isUnprocessableEntity());
        }
    }

    @Test
    void productLookupReturnsCurrentOptions() throws Exception {
        mvc.perform(get(ROOT + "/products/" + PASTA).header("Authorization", TABLE_ONE))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("Pasta"))
                .andExpect(jsonPath("$.extras['" + CHEESE + "'].maximumQuantity").value(2));

        mvc.perform(get(ROOT + "/products/" + UUID.randomUUID()).header("Authorization", TABLE_ONE))
                .andExpect(status().isNotFound());
    }

    @Test
    void concurrentAddsToAnExistingCartKeepAllItems() throws Exception {
        addPasta(1, 1).andExpect(status().isCreated());

        try (var pool = Executors.newFixedThreadPool(4)) {
            List<Callable<Integer>> requests = IntStream.range(0, 8)
                    .mapToObj(i -> (Callable<Integer>) () -> addWater().andReturn().getResponse().getStatus())
                    .toList();
            for (var result : pool.invokeAll(requests)) {
                assertThat(result.get()).isEqualTo(201);
            }
        }

        validateCart()
                .andExpect(jsonPath("$.items.length()").value(9))
                .andExpect(jsonPath("$.total").value(39.60));
    }

    @Test
    void concurrentFirstAddsCreateOnlyOneCart() throws Exception {
        int successful = 0;
        try (var pool = Executors.newFixedThreadPool(4)) {
            var start = new CountDownLatch(1);
            var results = IntStream.range(0, 4)
                    .mapToObj(i -> pool.submit(() -> {
                        start.await();
                        return addWater().andReturn().getResponse().getStatus();
                    }))
                    .toList();
            start.countDown();

            for (var result : results) {
                int status = result.get();
                assertThat(status).isIn(201, 409);
                if (status == 201) {
                    successful++;
                }
            }
        }

        assertThat(successful).isPositive();
        assertThat(drafts.count()).isEqualTo(1);
        var expectedTotal = new BigDecimal("3.20").multiply(BigDecimal.valueOf(successful));
        validateCart()
                .andExpect(jsonPath("$.items.length()").value(successful))
                .andExpect(jsonPath("$.total").value(expectedTotal.doubleValue()));
    }

    private void menuContains(CartCatalog.Product product) {
        when(catalog.products()).thenReturn(List.of(product));
    }

    private ResultActions postItem(String json) throws Exception {
        return mvc.perform(post(ROOT + "/current/items")
                .header("Authorization", TABLE_ONE)
                .contentType(MediaType.APPLICATION_JSON)
                .content(json));
    }

    private ResultActions addPasta(int quantity, int cheeseQuantity) throws Exception {
        return postItem(input(PASTA, quantity, "  No salt  ", extras(cheeseQuantity)));
    }

    private ResultActions addWater() throws Exception {
        return postItem(input(WATER, 1, "", "[]"));
    }

    private ResultActions validateCart() throws Exception {
        return mvc.perform(post(ROOT + "/current/validate").header("Authorization", TABLE_ONE));
    }

    private static String input(UUID productId, int quantity, String note, String extras) {
        return "{\"productId\":\"%s\",\"quantity\":%d,\"note\":\"%s\",\"extras\":%s}"
                .formatted(productId, quantity, note, extras);
    }

    private static String extras(int cheeseQuantity) {
        return "[{\"extraId\":\"%s\",\"quantity\":%d}]".formatted(CHEESE, cheeseQuantity);
    }
}
