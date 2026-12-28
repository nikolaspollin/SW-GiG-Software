package de.oth.swgigbackend.order;

import com.jayway.jsonpath.JsonPath;
import de.oth.swgigbackend.category.domain.Category;
import de.oth.swgigbackend.category.persistence.CategoryRepository;
import de.oth.swgigbackend.menu.application.GuestMenuService;
import de.oth.swgigbackend.preparation.application.PreparationTicketService;
import de.oth.swgigbackend.preparation.domain.PreparationStation;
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
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.function.Supplier;

import static de.oth.swgigbackend.menu.domain.LifecycleStatus.ACTIVE;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doCallRealMethod;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * US43 (T03): guests can retry an order safely during connection problems.
 * The restaurant never receives an order or a kitchen/bar ticket twice, and a failed attempt leaves nothing behind.
 */
@SpringBootTest(properties = "spring.datasource.url=jdbc:h2:mem:order-retry-tests;DB_CLOSE_DELAY=-1")
@AutoConfigureMockMvc
@ActiveProfiles("cart-demo")
class OrderRetryIntegrationTests {
    private static final String ORDERS = "/orders";
    private static final String CART = "/order-drafts/current";
    private static final String TABLE_ONE = "Bearer demo-table-1";
    private static final String TABLE_TWO = "Bearer demo-table-2";
    private static final int RETRIES = 10;

    @Autowired private MockMvc mvc;
    @Autowired private TransactionTemplate transaction;
    @Autowired private OrderRepository orders;
    @Autowired private PreparationTicketRepository tickets;
    @Autowired private RoutingRuleRepository rules;
    @Autowired private PreparationStationRepository stations;
    @Autowired private ProductRepository products;
    @Autowired private CategoryRepository categories;
    @MockitoBean private GuestMenuService guestMenuService;
    @MockitoSpyBean private PreparationTicketService ticketService;

    private Product pasta;
    private Product water;

    @BeforeEach
    void setUp() throws Exception {
        reset(ticketService);
        emptyCart(TABLE_ONE);
        emptyCart(TABLE_TWO);
        orders.deleteAll();
        tickets.deleteAll();
        rules.deleteAllInBatch();
        stations.deleteAllInBatch();
        products.deleteAllInBatch();
        categories.deleteAllInBatch();

        var mains = categories.save(new Category("Hauptgerichte", "mains", ACTIVE));
        var drinks = categories.save(new Category("Getränke", "drinks", ACTIVE));
        pasta = products.save(new Product("Pasta", null, new BigDecimal("12.50"), ACTIVE, true, mains));
        water = products.save(new Product("Mineralwasser", null, new BigDecimal("3.20"), ACTIVE, true, drinks));
        when(guestMenuService.isOnCurrentMenu(pasta.getId())).thenReturn(true);
        when(guestMenuService.isOnCurrentMenu(water.getId())).thenReturn(true);
        var kitchen = stations.save(new PreparationStation("Küche", PreparationStation.Type.KITCHEN, true, true, 4));
        var bar = stations.save(new PreparationStation("Schänke", PreparationStation.Type.BAR, true, true, 2));
        rules.save(new RoutingRule(kitchen, RoutingRule.TargetType.CATEGORY, mains.getId(), true));
        rules.save(new RoutingRule(bar, RoutingRule.TargetType.CATEGORY, drinks.getId(), true));
    }

    @Test
    void tenRetriesWithOneKeyCreateOneOrderAndOneTicketSet() throws Exception {
        addItem(pasta, 2);
        addItem(water, 1);
        var key = UUID.randomUUID();
        // The guest keeps pressing "Place order" for the cart they saw, e.g. because responses get lost.
        var version = cartVersion(TABLE_ONE);

        var orderIds = new ArrayList<UUID>();
        var statuses = new ArrayList<Integer>();
        for (int attempt = 0; attempt < RETRIES; attempt++) {
            var result = submit(TABLE_ONE, key, version).andReturn();
            statuses.add(result.getResponse().getStatus());
            orderIds.add(orderId(result));
        }

        assertThat(statuses.getFirst()).isEqualTo(201);
        assertThat(statuses.subList(1, RETRIES)).containsOnly(200);
        assertThat(orderIds).containsOnly(orderIds.getFirst());
        assertOneOrderWithOneTicketPerStation();
    }

    @Test
    void parallelSubmissionsWithOneKeyReturnTheSameOrder() throws Exception {
        addItem(pasta, 1);
        addItem(water, 1);
        var key = UUID.randomUUID();
        var version = cartVersion(TABLE_ONE);

        var results = inParallel(RETRIES, () -> submit(TABLE_ONE, key, version).andReturn());

        assertThat(results).extracting(result -> result.getResponse().getStatus())
                .containsOnly(200, 201)
                .filteredOn(status -> status == 201).hasSize(1);
        assertThat(results).extracting(OrderRetryIntegrationTests::orderId)
                .containsOnly(orders.findAll().getFirst().id);
        assertOneOrderWithOneTicketPerStation();
    }

    @Test
    void anInterruptedSubmissionStoresNothingAndCanBeRetried() throws Exception {
        addItem(pasta, 1);
        addItem(water, 1);
        var key = UUID.randomUUID();
        var version = cartVersion(TABLE_ONE);

        // The connection breaks after the tickets were created but before the order is saved.
        // createForOrder only runs inside a transaction, so the stub is set up in one as well.
        transaction.executeWithoutResult(status -> doAnswer(invocation -> {
            invocation.callRealMethod();
            throw new IllegalStateException("Connection to the database was lost.");
        }).doCallRealMethod().when(ticketService).createForOrder(any(), any(), any()));

        assertThatThrownBy(() -> submit(TABLE_ONE, key, version))
                .hasRootCauseMessage("Connection to the database was lost.");
        assertThat(orders.count()).isZero();
        assertThat(tickets.count()).isZero();
        assertCartHasItems(TABLE_ONE, 2);

        // Retrying the same attempt places the order exactly once.
        submit(TABLE_ONE, key, version).andExpect(status().isCreated());
        submit(TABLE_ONE, key, version).andExpect(status().isOk());
        assertOneOrderWithOneTicketPerStation();
    }

    @Test
    void validationErrorsCreateNoRecords() throws Exception {
        addItem(pasta, 1);
        var version = cartVersion(TABLE_ONE);

        // Malformed requests
        for (String invalid : List.of("{}", "[]", "{\"submissionKey\":\"abc\",\"cartVersion\":\"" + version + "\"}",
                "{\"submissionKey\":\"" + UUID.randomUUID() + "\"}")) {
            mvc.perform(post(ORDERS).header("Authorization", TABLE_ONE)
                            .contentType(MediaType.APPLICATION_JSON).content(invalid))
                    .andExpect(status().isBadRequest());
        }
        // Missing or unknown access, closed session
        mvc.perform(post(ORDERS).contentType(MediaType.APPLICATION_JSON).content(body(UUID.randomUUID(), version)))
                .andExpect(status().isUnauthorized());
        submit("Bearer revoked", UUID.randomUUID(), version).andExpect(status().isUnauthorized());
        submit("Bearer demo-closed-table", UUID.randomUUID(), version).andExpect(status().isConflict());
        // A cart version the guest never saw
        submit(TABLE_ONE, UUID.randomUUID(), "outdated").andExpect(status().isConflict());
        // An empty cart (table two)
        submit(TABLE_TWO, UUID.randomUUID(), cartVersion(TABLE_TWO)).andExpect(status().isUnprocessableEntity());
        // A sold-out product
        setAvailable(pasta, false);
        submit(TABLE_ONE, UUID.randomUUID(), cartVersion(TABLE_ONE)).andExpect(status().isUnprocessableEntity());

        assertThat(orders.count()).isZero();
        assertThat(tickets.count()).isZero();
        assertCartHasItems(TABLE_ONE, 1);

        // Once the product is back, the cart can still be ordered.
        setAvailable(pasta, true);
        submit(TABLE_ONE, UUID.randomUUID(), cartVersion(TABLE_ONE)).andExpect(status().isCreated());
        assertThat(orders.count()).isOne();
        assertThat(tickets.count()).isOne();
    }

    private void assertOneOrderWithOneTicketPerStation() throws Exception {
        assertThat(orders.count()).isOne();
        var orderId = orders.findAll().getFirst().id;
        transaction.executeWithoutResult(status -> {
            var all = tickets.findAll();
            assertThat(all).hasSize(2).allSatisfy(ticket -> {
                assertThat(ticket.getOrderId()).isEqualTo(orderId);
                assertThat(ticket.getItems()).hasSize(1);
            });
            assertThat(all).extracting(ticket -> ticket.getStation().getType())
                    .containsExactlyInAnyOrder(PreparationStation.Type.KITCHEN, PreparationStation.Type.BAR);
        });
        assertCartHasItems(TABLE_ONE, 0);
    }

    private void assertCartHasItems(String table, int count) throws Exception {
        mvc.perform(get(CART).header("Authorization", table))
                .andExpect(jsonPath("$.items.length()").value(count));
    }

    private void setAvailable(Product product, boolean available) {
        transaction.executeWithoutResult(status -> {
            var current = products.findById(product.getId()).orElseThrow();
            current.update(current.getName(), null, current.getPrice(), ACTIVE, available, current.getCategory());
        });
    }

    private void addItem(Product product, int quantity) throws Exception {
        mvc.perform(post(CART + "/items").header("Authorization", TABLE_ONE)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"productId\":\"%s\",\"quantity\":%d,\"note\":\"\",\"extras\":[]}"
                                .formatted(product.getId(), quantity)))
                .andExpect(status().isCreated());
    }

    private void emptyCart(String table) throws Exception {
        String cart = mvc.perform(get(CART).header("Authorization", table))
                .andReturn().getResponse().getContentAsString();
        List<String> itemIds = JsonPath.read(cart, "$.items[*].id");
        for (String itemId : itemIds) {
            mvc.perform(delete(CART + "/items/" + itemId).header("Authorization", table));
        }
    }

    private String cartVersion(String table) throws Exception {
        String cart = mvc.perform(get(CART).header("Authorization", table))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        return JsonPath.read(cart, "$.version");
    }

    private ResultActions submit(String table, UUID key, String cartVersion) throws Exception {
        return mvc.perform(post(ORDERS).header("Authorization", table)
                .contentType(MediaType.APPLICATION_JSON)
                .content(body(key, cartVersion)));
    }

    private static String body(UUID key, String cartVersion) {
        return "{\"submissionKey\":\"%s\",\"cartVersion\":\"%s\"}".formatted(key, cartVersion);
    }

    private static UUID orderId(MvcResult result) {
        try {
            return UUID.fromString(JsonPath.read(result.getResponse().getContentAsString(), "$.id"));
        } catch (Exception exception) {
            throw new AssertionError("No order in the response (status " + result.getResponse().getStatus() + ")",
                    exception);
        }
    }

    private interface Request {
        MvcResult send() throws Exception;
    }

    private static List<MvcResult> inParallel(int requests, Request request) throws Exception {
        var results = new ArrayList<MvcResult>();
        try (var pool = Executors.newFixedThreadPool(requests)) {
            var start = new CountDownLatch(1);
            var pending = new ArrayList<Future<MvcResult>>();
            for (int i = 0; i < requests; i++) {
                pending.add(pool.submit(() -> {
                    start.await();
                    return request.send();
                }));
            }
            start.countDown();
            for (var result : pending) {
                results.add(result.get());
            }
        }
        return results;
    }
}
