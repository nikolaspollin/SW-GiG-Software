package de.oth.swgigbackend.cart;

import com.jayway.jsonpath.JsonPath;
import de.oth.swgigbackend.allergen.api.AllergenResponse;
import de.oth.swgigbackend.menu.application.GuestMenuService;
import de.oth.swgigbackend.security.WithManagerSession;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.anonymous;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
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
@WithManagerSession
class ServiceDraftIntegrationTests {
    private static final String TABLES = "/service/tables";
    private static final String GUEST_CART = "/order-drafts/current";
    private static final String GUEST = "Bearer demo-table-1";
    private static final UUID PASTA = UUID.fromString("10000000-0000-0000-0000-000000000001");
    private static final UUID SOLD_OUT = UUID.fromString("10000000-0000-0000-0000-000000000002");
    private static final UUID INACTIVE = UUID.fromString("10000000-0000-0000-0000-000000000003");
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

    @MockitoBean
    OpenTables openTables;

    @BeforeEach
    void setUp() {
        drafts.deleteAll();
        var cheese = new CartCatalog.Extra(CHEESE, "Parmesan", new BigDecimal("1.50"), 2);
        when(catalog.products()).thenReturn(List.of(
                new CartCatalog.Product(PASTA, "Pasta", new BigDecimal("12.50"), true, true,
                        Map.of(CHEESE, cheese), List.of(new AllergenResponse(WHEAT, "Weizen"))),
                new CartCatalog.Product(SOLD_OUT, "Pasta Trüffel", new BigDecimal("19.00"), true, false,
                        Map.of(), List.of()),
                new CartCatalog.Product(INACTIVE, "Pasta Alt", new BigDecimal("9.00"), false, true,
                        Map.of(), List.of())));
        when(guestMenuService.isOnCurrentMenu(PASTA)).thenReturn(true);
        // Session 1 is the one the guest token demo-table-1 belongs to.
        when(openTables.findAll()).thenReturn(IntStream.of(10, 2, 1)
                .mapToObj(number -> new OpenTables.OpenTable(session(number), "Tisch " + number))
                .toList());
    }

    @Test
    void onlyServiceAndManagersCanOpenTables() throws Exception {
        mvc.perform(get(TABLES).with(anonymous()).header("Authorization", GUEST)).andExpect(status().isUnauthorized());
        mvc.perform(get(TABLES).with(user("cook").roles("KITCHEN"))).andExpect(status().isForbidden());
        mvc.perform(get(TABLES).with(user("waiter").roles("SERVICE"))).andExpect(status().isOk());
    }

    @Test
    void createsEditsAndRemovesDraftItems() throws Exception {
        String body = add(2, PASTA, 2, 1)
                .andExpect(status().isCreated())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.tableName").value("Tisch 2"))
                .andExpect(jsonPath("$.draft.total").value(28.00))
                .andReturn().getResponse().getContentAsString();
        String item = draft(2) + "/items/" + JsonPath.read(body, "$.draft.items[0].id");

        mvc.perform(put(item).contentType(MediaType.APPLICATION_JSON).content(input(PASTA, 3, 0)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.draft.items[0].quantity").value(3))
                .andExpect(jsonPath("$.draft.total").value(37.50));
        mvc.perform(get(draft(2))).andExpect(jsonPath("$.draft.total").value(37.50));

        // The item belongs to table 2, so it cannot be changed through another table.
        mvc.perform(delete(item.replace(session(2).toString(), session(10).toString())))
                .andExpect(status().isNotFound());

        mvc.perform(delete(item))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.draft.items").isEmpty());
    }

    @Test
    void staffAndGuestsShareOneDraftWithTheSamePrices() throws Exception {
        mvc.perform(post(GUEST_CART + "/items").header("Authorization", GUEST)
                .contentType(MediaType.APPLICATION_JSON).content(input(PASTA, 1, 2))).andExpect(status().isCreated());
        add(1, PASTA, 1, 2).andExpect(status().isCreated());

        String staff = mvc.perform(get(draft(1))).andReturn().getResponse().getContentAsString();
        String guest = mvc.perform(get(GUEST_CART).header("Authorization", GUEST))
                .andExpect(jsonPath("$.items.length()").value(2))
                .andExpect(jsonPath("$.total").value(31.00))
                .andReturn().getResponse().getContentAsString();
        assertThat((Object) JsonPath.read(staff, "$.draft")).isEqualTo(JsonPath.read(guest, "$"));
        assertThat(drafts.count()).isEqualTo(1);
    }

    @Test
    void appliesTheSameValidationAsTheGuestCart() throws Exception {
        add(1, PASTA, 0, 0).andExpect(status().isBadRequest());
        add(1, PASTA, 100, 0).andExpect(status().isBadRequest());
        add(1, PASTA, 1, 3).andExpect(status().isUnprocessableEntity());
        add(1, SOLD_OUT, 1, 0).andExpect(status().isUnprocessableEntity());
        add(1, INACTIVE, 1, 0).andExpect(status().isUnprocessableEntity());
        add(1, UUID.randomUUID(), 1, 0).andExpect(status().isUnprocessableEntity());
        assertThat(drafts.count()).isZero();
    }

    @Test
    void rejectsTablesWithoutAnOpenSession() throws Exception {
        add(1, PASTA, 1, 0).andExpect(status().isCreated());
        when(openTables.findAll()).thenReturn(List.of());

        add(1, PASTA, 1, 0).andExpect(status().isConflict());
        mvc.perform(get(draft(1))).andExpect(status().isConflict());
        mvc.perform(get(TABLES)).andExpect(status().isOk()).andExpect(jsonPath("$.content").isEmpty());
    }

    @Test
    void listsTablesInPagesAndNaturalOrder() throws Exception {
        add(10, PASTA, 3, 0);

        mvc.perform(get(TABLES).param("size", "2"))
                .andExpect(jsonPath("$.content[*].tableName", contains("Tisch 1", "Tisch 2")))
                .andExpect(jsonPath("$.content[0].servings").value(0))
                .andExpect(jsonPath("$.content[0].updatedAt").isEmpty())
                .andExpect(jsonPath("$.page.totalElements").value(3))
                .andExpect(jsonPath("$.page.totalPages").value(2));
        mvc.perform(get(TABLES).param("size", "2").param("page", "1"))
                .andExpect(jsonPath("$.content[*].tableName", contains("Tisch 10")))
                .andExpect(jsonPath("$.content[0].servings").value(3));
        mvc.perform(get(TABLES).param("page", "5")).andExpect(jsonPath("$.content").isEmpty());
    }

    @Test
    void sortsByTableOrLastChange() throws Exception {
        draftChangedAt(1, "2026-12-18T12:00:00Z");
        draftChangedAt(2, "2026-12-19T12:00:00Z");

        mvc.perform(get(TABLES).param("sort", "tableName,desc"))
                .andExpect(jsonPath("$.content[*].tableName", contains("Tisch 10", "Tisch 2", "Tisch 1")));
        mvc.perform(get(TABLES).param("sort", "updatedAt,desc"))
                .andExpect(jsonPath("$.content[*].tableName", contains("Tisch 2", "Tisch 1", "Tisch 10")));
        mvc.perform(get(TABLES).param("sort", "updatedAt"))
                .andExpect(jsonPath("$.content[*].tableName", contains("Tisch 1", "Tisch 2", "Tisch 10")));
        mvc.perform(get(TABLES).param("sort", "unknown")).andExpect(status().isBadRequest());
    }

    @Test
    void searchesDraftsByTableAndDate() throws Exception {
        draftChangedAt(1, "2026-12-18T12:00:00Z");
        draftChangedAt(2, "2026-12-19T12:00:00Z");

        mvc.perform(get(TABLES).param("tableName", " tisch 1 "))
                .andExpect(jsonPath("$.content[*].tableName", contains("Tisch 1", "Tisch 10")));
        mvc.perform(get(TABLES).param("withDraft", "true"))
                .andExpect(jsonPath("$.content[*].tableName", contains("Tisch 1", "Tisch 2")));
        // from is inclusive, until is exclusive
        mvc.perform(get(TABLES).param("from", "2026-12-18T12:00:00Z").param("until", "2026-12-19T12:00:00Z"))
                .andExpect(jsonPath("$.content[*].tableName", contains("Tisch 1")));
        mvc.perform(get(TABLES).param("from", "2026-12-18T12:00:00Z").param("tableName", "2"))
                .andExpect(jsonPath("$.content[*].tableName", contains("Tisch 2")));
        mvc.perform(get(TABLES).param("from", "yesterday")).andExpect(status().isBadRequest());
    }

    @Test
    void anEmptiedDraftNoLongerCounts() throws Exception {
        String body = add(1, PASTA, 1, 0).andReturn().getResponse().getContentAsString();
        mvc.perform(delete(draft(1) + "/items/" + JsonPath.read(body, "$.draft.items[0].id")))
                .andExpect(status().isOk());

        mvc.perform(get(TABLES).param("withDraft", "true")).andExpect(jsonPath("$.content").isEmpty());
    }

    @Test
    void offersOnlyProductsThatCanBeOrdered() throws Exception {
        mvc.perform(get("/service/products").param("name", "PASTA"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[*].name", contains("Pasta")))
                .andExpect(jsonPath("$.content[0].extras['" + CHEESE + "'].maximumQuantity").value(2))
                .andExpect(jsonPath("$.content[0].allergens[0].name").value("Weizen"))
                .andExpect(jsonPath("$.page.totalElements").value(1));
        mvc.perform(get("/service/products").param("name", "Pizza")).andExpect(jsonPath("$.content").isEmpty());

        // Sold-out products can still be opened to look at an existing item, removed ones cannot.
        mvc.perform(get("/service/products/" + SOLD_OUT)).andExpect(jsonPath("$.available").value(false));
        mvc.perform(get("/service/products/" + INACTIVE)).andExpect(status().isNotFound());
    }

    private void draftChangedAt(int table, String time) throws Exception {
        add(table, PASTA, 1, 0).andExpect(status().isCreated());
        var draft = drafts.findFilledBySessionIds(List.of(session(table))).getFirst();
        draft.updatedAt = Instant.parse(time);
        drafts.save(draft);
    }

    private ResultActions add(int table, UUID productId, int quantity, int cheese) throws Exception {
        return mvc.perform(post(draft(table) + "/items")
                .contentType(MediaType.APPLICATION_JSON).content(input(productId, quantity, cheese)));
    }

    private static UUID session(int table) {
        return new UUID(0, table);
    }

    private static String draft(int table) {
        return TABLES + "/" + session(table) + "/draft";
    }

    private static String input(UUID productId, int quantity, int cheese) {
        var extras = cheese == 0 ? "" : "{\"extraId\":\"%s\",\"quantity\":%d}".formatted(CHEESE, cheese);
        return "{\"productId\":\"%s\",\"quantity\":%d,\"note\":\"\",\"extras\":[%s]}"
                .formatted(productId, quantity, extras);
    }
}
