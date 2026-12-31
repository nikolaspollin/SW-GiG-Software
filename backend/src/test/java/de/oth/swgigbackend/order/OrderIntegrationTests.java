package de.oth.swgigbackend.order;

import com.jayway.jsonpath.JsonPath;
import de.oth.swgigbackend.category.domain.Category;
import de.oth.swgigbackend.category.persistence.CategoryRepository;
import de.oth.swgigbackend.extra.domain.Extra;
import de.oth.swgigbackend.menu.domain.Menu;
import de.oth.swgigbackend.menu.domain.MenuCategory;
import de.oth.swgigbackend.menu.domain.RegularServingDays;
import de.oth.swgigbackend.menu.domain.ServingTimeWindow;
import de.oth.swgigbackend.menu.persistence.MenuCategoryRepository;
import de.oth.swgigbackend.menu.persistence.MenuRepository;
import de.oth.swgigbackend.preparation.domain.PreparationStation;
import de.oth.swgigbackend.preparation.domain.PreparationTicket;
import de.oth.swgigbackend.preparation.domain.RoutingRule;
import de.oth.swgigbackend.preparation.persistence.PreparationStationRepository;
import de.oth.swgigbackend.preparation.persistence.PreparationTicketRepository;
import de.oth.swgigbackend.preparation.persistence.RoutingRuleRepository;
import de.oth.swgigbackend.product.domain.Product;
import de.oth.swgigbackend.product.persistence.ProductRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.time.DayOfWeek;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.function.Supplier;
import java.util.stream.Collectors;

import static de.oth.swgigbackend.menu.domain.LifecycleStatus.ACTIVE;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;
import static org.hamcrest.Matchers.containsInAnyOrder;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = "spring.datasource.url=jdbc:h2:mem:order-tests;DB_CLOSE_DELAY=-1")
@AutoConfigureMockMvc
@ActiveProfiles("cart-demo")
class OrderIntegrationTests {
    private static final String ORDERS = "/orders";
    private static final String CART = "/order-drafts/current";
    private static final String TABLE_ONE = "Bearer demo-table-1";
    private static final String TABLE_TWO = "Bearer demo-table-2";
    // The cart lists items in no particular order, so tests find them by name.
    private static final String PASTA_ITEM = "$.items[?(@.name == 'Pasta')]";
    private static final String WATER_ITEM = "$.items[?(@.name == 'Mineralwasser')]";

    @Autowired private MockMvc mvc;
    @Autowired private TransactionTemplate transaction;
    @Autowired private OrderRepository orders;
    @Autowired private PreparationTicketRepository tickets;
    @Autowired private RoutingRuleRepository rules;
    @Autowired private PreparationStationRepository stations;
    @Autowired private ProductRepository products;
    @Autowired private CategoryRepository categories;
    @Autowired private MenuRepository menus;
    @Autowired private MenuCategoryRepository assignments;

    private Product pasta;
    private Product water;
    private PreparationStation kitchen;
    private PreparationStation bar;

    @BeforeEach
    void setUp() throws Exception {
        emptyCart(TABLE_ONE);
        emptyCart(TABLE_TWO);
        orders.deleteAll();
        tickets.deleteAll();
        rules.deleteAllInBatch();
        stations.deleteAllInBatch();
        assignments.deleteAllInBatch();
        menus.deleteAllInBatch();
        products.deleteAll();
        categories.deleteAll();

        var mains = categories.save(new Category("Hauptgerichte", "mains", ACTIVE));
        var drinks = categories.save(new Category("Getränke", "drinks", ACTIVE));
        pasta = products.save(new Product("Pasta", null, new BigDecimal("12.50"), ACTIVE, true, mains));
        water = products.save(new Product("Mineralwasser", null, new BigDecimal("3.20"), ACTIVE, true, drinks));
        var menu = menus.save(new Menu("Tageskarte", ACTIVE,
                new RegularServingDays(EnumSet.allOf(DayOfWeek.class)),
                new ServingTimeWindow(LocalTime.MIDNIGHT, LocalTime.MIDNIGHT)));
        assignments.saveAll(List.of(new MenuCategory(menu, mains, 1, null),
                new MenuCategory(menu, drinks, 2, null)));
        kitchen = stations.save(new PreparationStation("Küche", PreparationStation.Type.KITCHEN, true, true, 4));
        bar = stations.save(new PreparationStation("Schänke", PreparationStation.Type.BAR, true, true, 2));
        rules.save(new RoutingRule(kitchen, RoutingRule.TargetType.CATEGORY, mains.getId(), true));
        rules.save(new RoutingRule(bar, RoutingRule.TargetType.CATEGORY, drinks.getId(), true));
    }

    @Test
    void submitsTheCartWithPriceSnapshotsAndSendsItToTheStations() throws Exception {
        // Configure real extras at both levels and order them through the guest cart.
        var extraIds = inTransaction(() -> {
            var product = products.findById(pasta.getId()).orElseThrow();
            var category = product.getCategory();
            category.replaceExtras(List.of(new Extra.Values(null, "Parmesan", new BigDecimal("1.50"), 2)));
            product.replaceExtras(List.of(new Extra.Values(null, "Oliven", new BigDecimal("0.75"), 1)));
            return List.of(category.getExtras().getFirst().values().id(), product.getExtras().getFirst().values().id());
        });
        mvc.perform(post(CART + "/items").header("Authorization", TABLE_ONE)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"productId":"%s","quantity":2,"note":"  No garlic ","extras":[
                                    {"extraId":"%s","quantity":2}, {"extraId":"%s","quantity":1}
                                ]}
                                """.formatted(pasta.getId(), extraIds.getFirst(), extraIds.getLast())))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.items[0].unitPrice").value(16.25));
        addItem(TABLE_ONE, water, 1, "");

        var result = submit(TABLE_ONE, UUID.randomUUID())
                .andExpect(status().isCreated())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.tableName").value("Tisch 1"))
                .andExpect(jsonPath("$.source").value("QR"))
                .andExpect(jsonPath("$.submittedAt").isNotEmpty())
                .andExpect(jsonPath("$.items.length()").value(2))
                .andExpect(jsonPath(PASTA_ITEM + ".quantity").value(2))
                .andExpect(jsonPath(PASTA_ITEM + ".note").value("No garlic"))
                .andExpect(jsonPath(PASTA_ITEM + ".extras[*].name", containsInAnyOrder("Parmesan", "Oliven")))
                .andExpect(jsonPath(PASTA_ITEM + ".unitPrice").value(16.25))
                .andExpect(jsonPath(PASTA_ITEM + ".total").value(32.50))
                .andExpect(jsonPath(WATER_ITEM + ".total").value(3.20))
                .andExpect(jsonPath("$.total").value(35.70))
                .andExpect(jsonPath("$.currency").value("EUR"))
                .andReturn();
        UUID orderId = id(result, "$.id");
        UUID pastaItem = id(result, PASTA_ITEM + ".id");
        UUID waterItem = id(result, WATER_ITEM + ".id");
        assertThat(result.getResponse().getHeader("Location")).endsWith(ORDERS + "/" + orderId);

        mvc.perform(get(CART).header("Authorization", TABLE_ONE))
                .andExpect(jsonPath("$.items").isEmpty());

        // One ticket per station, holding the order's own item IDs
        inTransaction(() -> {
            var byStation = tickets.findAll().stream()
                    .collect(Collectors.toMap(ticket -> ticket.getStation().getId(), ticket -> ticket));
            assertThat(byStation).containsOnlyKeys(kitchen.getId(), bar.getId());
            PreparationTicket kitchenTicket = byStation.get(kitchen.getId());
            assertThat(kitchenTicket.getOrderId()).isEqualTo(orderId);
            assertThat(kitchenTicket.getTableName()).isEqualTo("Tisch 1");
            assertThat(kitchenTicket.getItems()).singleElement().satisfies(item -> {
                assertThat(item.orderItemId()).isEqualTo(pastaItem);
                assertThat(item.quantity()).isEqualTo(2);
                assertThat(item.note()).isEqualTo("No garlic");
                assertThat(item.extras()).contains("2 × Parmesan", "Oliven");
            });
            assertThat(byStation.get(bar.getId()).getItems()).singleElement()
                    .satisfies(item -> assertThat(item.orderItemId()).isEqualTo(waterItem));

            var order = orders.findById(orderId).orElseThrow();
            assertThat(order.items).extracting(item -> item.productName, item -> item.stationId)
                    .containsExactlyInAnyOrder(tuple("Pasta", kitchen.getId()), tuple("Mineralwasser", bar.getId()));
            return null;
        });

        // Later menu changes do not change the confirmed order.
        inTransaction(() -> {
            var current = products.findById(pasta.getId()).orElseThrow();
            current.update("Pasta al forno", null, new BigDecimal("14.00"), ACTIVE, false, current.getCategory());
            current.replaceExtras(List.of());
            current.getCategory().replaceExtras(List.of());
            return null;
        });
        mvc.perform(get(ORDERS + "/" + orderId).header("Authorization", TABLE_ONE))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath(PASTA_ITEM + ".extras[*].name", containsInAnyOrder("Parmesan", "Oliven")))
                .andExpect(jsonPath(PASTA_ITEM + ".unitPrice").value(16.25))
                .andExpect(jsonPath("$.total").value(35.70));
    }

    @Test
    void retryWithTheSameKeyReturnsTheSameOrder() throws Exception {
        addItem(TABLE_ONE, pasta, 1, "");
        var key = UUID.randomUUID();
        String version = cartVersion(TABLE_ONE);

        // A retry sends exactly the same request again.
        UUID first = id(submit(TABLE_ONE, key, version).andExpect(status().isCreated()).andReturn(), "$.id");
        UUID retried = id(submit(TABLE_ONE, key, version).andExpect(status().isOk()).andReturn(), "$.id");

        assertThat(retried).isEqualTo(first);
        assertThat(orders.count()).isOne();
        assertThat(tickets.count()).isOne();

        // A new attempt finds the cart already ordered and empty.
        submit(TABLE_ONE, UUID.randomUUID()).andExpect(status().isUnprocessableEntity());
        assertThat(orders.count()).isOne();
    }

    @Test
    void ordersOnlyTheCartTheGuestConfirmed() throws Exception {
        addItem(TABLE_ONE, pasta, 1, "");
        String seen = cartVersion(TABLE_ONE);

        // Another guest at the table changes the quantity before the first one places the order.
        String cart = mvc.perform(get(CART).header("Authorization", TABLE_ONE))
                .andReturn().getResponse().getContentAsString();
        List<String> pastaItem = JsonPath.read(cart, PASTA_ITEM + ".id");
        mvc.perform(put(CART + "/items/" + pastaItem.getFirst()).header("Authorization", TABLE_ONE)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(itemJson(pasta, 3)))
                .andExpect(status().isOk());

        submit(TABLE_ONE, UUID.randomUUID(), seen)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.detail").value(
                        "Your cart changed since you last saw it. Check it and place your order again."))
                .andExpect(jsonPath("$.cart" + PASTA_ITEM.substring(1) + ".quantity").value(3))
                .andExpect(jsonPath("$.cart.total").value(37.50))
                .andExpect(jsonPath("$.cart.version").value(cartVersion(TABLE_ONE)));
        assertNothingOrdered(1);

        // A price change also needs a new confirmation.
        seen = cartVersion(TABLE_ONE);
        inTransaction(() -> {
            var current = products.findById(pasta.getId()).orElseThrow();
            current.update("Pasta", null, new BigDecimal("13.00"), ACTIVE, true, current.getCategory());
            return null;
        });
        submit(TABLE_ONE, UUID.randomUUID(), seen)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.cart.total").value(39.00));
        assertNothingOrdered(1);

        submit(TABLE_ONE, UUID.randomUUID(), cartVersion(TABLE_ONE))
                .andExpect(status().isCreated())
                .andExpect(jsonPath(PASTA_ITEM + ".quantity").value(3))
                .andExpect(jsonPath("$.total").value(39.00));
    }

    @Test
    void aKeyIsNotReplayedForADifferentCart() throws Exception {
        addItem(TABLE_ONE, pasta, 1, "");
        var key = UUID.randomUUID();
        // The guest never receives this response.
        submit(TABLE_ONE, key).andExpect(status().isCreated());

        addItem(TABLE_ONE, water, 1, "");
        submit(TABLE_ONE, key)
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.detail").value(
                        "This submission key was already used for a different cart. Use a new key for this cart."));
        assertThat(orders.count()).isOne();
        mvc.perform(get(CART).header("Authorization", TABLE_ONE))
                .andExpect(jsonPath(WATER_ITEM + ".quantity").value(1));

        submit(TABLE_ONE, UUID.randomUUID())
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.items[0].name").value("Mineralwasser"));
    }

    @Test
    void parallelRetriesWithTheSameKeyCreateOneOrder() throws Exception {
        addItem(TABLE_ONE, pasta, 1, "");
        var key = UUID.randomUUID();

        var results = submitInParallel(8, () -> key);

        assertThat(results).extracting(MvcResult::getResponse)
                .extracting(response -> response.getStatus())
                .containsOnly(200, 201)
                .filteredOn(status -> status == 201).hasSize(1);
        assertThat(results).extracting(result -> id(result, "$.id")).containsOnly(orders.findAll().getFirst().id);
        assertThat(orders.count()).isOne();
        assertThat(tickets.count()).isOne();
    }

    @Test
    void twoGuestsOrderingTheSameCartCreateOneOrder() throws Exception {
        addItem(TABLE_ONE, pasta, 1, "");

        var results = submitInParallel(4, UUID::randomUUID);

        assertThat(results).extracting(result -> result.getResponse().getStatus())
                .containsOnly(201, 422)
                .filteredOn(status -> status == 201).hasSize(1);
        assertThat(orders.count()).isOne();
        assertThat(tickets.count()).isOne();
    }

    @Test
    void failedSubmissionsKeepTheCartAndStoreNothing() throws Exception {
        var key = UUID.randomUUID();
        submit(TABLE_ONE, key).andExpect(status().isUnprocessableEntity());

        addItem(TABLE_ONE, pasta, 1, "");
        addItem(TABLE_ONE, water, 2, "");

        // The bar has paused new orders.
        setAcceptingOrders(bar, false);
        submit(TABLE_ONE, key)
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.detail").value(
                        "Mineralwasser can't be prepared right now. Remove it from your cart or ask our staff."));
        assertNothingOrdered(2);

        // The water sold out in the meantime.
        setAcceptingOrders(bar, true);
        inTransaction(() -> {
            var current = products.findById(water.getId()).orElseThrow();
            current.update(current.getName(), null, current.getPrice(), ACTIVE, false, current.getCategory());
            return null;
        });
        submit(TABLE_ONE, key).andExpect(status().isUnprocessableEntity());
        assertNothingOrdered(2);

        // Once the cart is fixed, the same key still works because nothing was stored.
        String cart = mvc.perform(get(CART).header("Authorization", TABLE_ONE))
                .andReturn().getResponse().getContentAsString();
        List<String> waterItem = JsonPath.read(cart, WATER_ITEM + ".id");
        mvc.perform(delete(CART + "/items/" + waterItem.getFirst()).header("Authorization", TABLE_ONE))
                .andExpect(status().isOk());
        submit(TABLE_ONE, key)
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.items.length()").value(1))
                .andExpect(jsonPath("$.total").value(12.50));
    }

    @Test
    void guestsOnlyReachTheirOwnTablesOrders() throws Exception {
        addItem(TABLE_ONE, pasta, 1, "");
        UUID orderId = id(submit(TABLE_ONE, UUID.randomUUID()).andReturn(), "$.id");

        mvc.perform(get(ORDERS + "/" + orderId).header("Authorization", TABLE_ONE))
                .andExpect(status().isOk());
        mvc.perform(get(ORDERS + "/" + orderId).header("Authorization", TABLE_TWO))
                .andExpect(status().isNotFound());
        mvc.perform(get(ORDERS + "/" + UUID.randomUUID()).header("Authorization", TABLE_ONE))
                .andExpect(status().isNotFound());
        mvc.perform(get(ORDERS + "/" + orderId)).andExpect(status().isUnauthorized());
        mvc.perform(get(ORDERS + "/" + orderId).header("Authorization", "Bearer revoked"))
                .andExpect(status().isUnauthorized());

        // Submitting with table two's access never touches table one's cart or orders.
        addItem(TABLE_ONE, water, 1, "");
        submit(TABLE_TWO, UUID.randomUUID()).andExpect(status().isUnprocessableEntity());
        assertThat(orders.count()).isOne();
    }

    @Test
    void rejectsMissingAccessClosedSessionsAndInvalidKeys() throws Exception {
        addItem(TABLE_ONE, pasta, 1, "");

        mvc.perform(post(ORDERS).contentType(MediaType.APPLICATION_JSON).content(body(UUID.randomUUID(), "any")))
                .andExpect(status().isUnauthorized());
        submit("Bearer demo-closed-table", UUID.randomUUID(), "any").andExpect(status().isConflict());
        var key = UUID.randomUUID();
        for (String invalid : List.of("{}", "{\"submissionKey\":null}", "[]",
                "{\"submissionKey\":\"abc\",\"cartVersion\":\"%s\"}".formatted(cartVersion(TABLE_ONE)),
                "{\"submissionKey\":\"%s\"}".formatted(key),
                "{\"submissionKey\":\"%s\",\"cartVersion\":\" \"}".formatted(key))) {
            mvc.perform(post(ORDERS).header("Authorization", TABLE_ONE)
                            .contentType(MediaType.APPLICATION_JSON).content(invalid))
                    .andExpect(status().isBadRequest());
        }

        assertThat(orders.count()).isZero();
        mvc.perform(get(CART).header("Authorization", TABLE_ONE))
                .andExpect(jsonPath("$.items.length()").value(1));
    }

    private void assertNothingOrdered(int itemsInCart) throws Exception {
        assertThat(orders.count()).isZero();
        assertThat(tickets.count()).isZero();
        mvc.perform(get(CART).header("Authorization", TABLE_ONE))
                .andExpect(jsonPath("$.items.length()").value(itemsInCart));
    }

    private List<MvcResult> submitInParallel(int requests, Supplier<UUID> keys) throws Exception {
        var results = new ArrayList<MvcResult>();
        // All guests saw the same cart.
        String version = cartVersion(TABLE_ONE);
        try (var pool = Executors.newFixedThreadPool(requests)) {
            var start = new CountDownLatch(1);
            var pending = new ArrayList<Future<MvcResult>>();
            for (int i = 0; i < requests; i++) {
                var key = keys.get();
                pending.add(pool.submit(() -> {
                    start.await();
                    return submit(TABLE_ONE, key, version).andReturn();
                }));
            }
            start.countDown();
            for (var result : pending) {
                results.add(result.get());
            }
        }
        return results;
    }

    private void setAcceptingOrders(PreparationStation station, boolean accepting) {
        inTransaction(() -> {
            var current = stations.findById(station.getId()).orElseThrow();
            current.update(current.getName(), current.getType(), true, accepting, current.getCapacity());
            return null;
        });
    }

    private void addItem(String table, Product product, int quantity, String note) throws Exception {
        mvc.perform(post(CART + "/items").header("Authorization", table)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"productId\":\"%s\",\"quantity\":%d,\"note\":\"%s\",\"extras\":[]}"
                                .formatted(product.getId(), quantity, note)))
                .andExpect(status().isCreated());
    }

    private static String itemJson(Product product, int quantity) {
        return "{\"productId\":\"%s\",\"quantity\":%d,\"note\":\"\",\"extras\":[]}"
                .formatted(product.getId(), quantity);
    }

    private void emptyCart(String table) throws Exception {
        String cart = mvc.perform(get(CART).header("Authorization", table))
                .andReturn().getResponse().getContentAsString();
        List<String> itemIds = JsonPath.read(cart, "$.items[*].id");
        for (String itemId : itemIds) {
            mvc.perform(delete(CART + "/items/" + itemId).header("Authorization", table));
        }
    }

    // Places the order for the cart as the guest currently sees it.
    private ResultActions submit(String table, UUID key) throws Exception {
        return submit(table, key, cartVersion(table));
    }

    private ResultActions submit(String table, UUID key, String cartVersion) throws Exception {
        return mvc.perform(post(ORDERS).header("Authorization", table)
                .contentType(MediaType.APPLICATION_JSON)
                .content(body(key, cartVersion)));
    }

    private String cartVersion(String table) throws Exception {
        String cart = mvc.perform(get(CART).header("Authorization", table))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        return JsonPath.read(cart, "$.version");
    }

    private static String body(UUID key, String cartVersion) {
        return "{\"submissionKey\":\"%s\",\"cartVersion\":\"%s\"}".formatted(key, cartVersion);
    }

    private static UUID id(MvcResult result, String path) {
        try {
            Object value = JsonPath.read(result.getResponse().getContentAsString(), path);
            if (value instanceof List<?> matches) {
                assertThat(matches).hasSize(1);
                value = matches.getFirst();
            }
            return UUID.fromString((String) value);
        } catch (Exception exception) {
            throw new AssertionError("No " + path + " in the response", exception);
        }
    }

    private <T> T inTransaction(Supplier<T> work) {
        return transaction.execute(status -> work.get());
    }
}
