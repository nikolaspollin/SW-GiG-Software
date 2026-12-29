package de.oth.swgigbackend.order;

import com.jayway.jsonpath.JsonPath;
import com.sun.net.httpserver.HttpServer;
import de.oth.swgigbackend.category.domain.Category;
import de.oth.swgigbackend.category.persistence.CategoryRepository;
import de.oth.swgigbackend.preparation.domain.PreparationStation;
import de.oth.swgigbackend.preparation.domain.RoutingRule;
import de.oth.swgigbackend.preparation.persistence.PreparationStationRepository;
import de.oth.swgigbackend.preparation.persistence.PreparationTicketRepository;
import de.oth.swgigbackend.preparation.persistence.RoutingRuleRepository;
import de.oth.swgigbackend.product.domain.Product;
import de.oth.swgigbackend.product.persistence.ProductRepository;
import de.oth.swgigbackend.security.WithManagerSession;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.support.TransactionTemplate;

import java.io.IOException;
import java.math.BigDecimal;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;

import static de.oth.swgigbackend.menu.domain.LifecycleStatus.ACTIVE;
import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.hamcrest.Matchers.containsInAnyOrder;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** US20 (F10): service staff order for a table, optionally with a confirmation by email. */
@SpringBootTest(properties = {"spring.datasource.url=jdbc:h2:mem:service-order-tests;DB_CLOSE_DELAY=-1",
        "gig.email.token=test-token", "gig.email.sender=gig@example.com"})
@AutoConfigureMockMvc
@ActiveProfiles("cart-demo")
@WithManagerSession
class ServiceOrderIntegrationTests {
    private static final String TABLE = "/service/tables/00000000-0000-0000-0000-000000000001";
    private static final String OTHER_TABLE = "/service/tables/00000000-0000-0000-0000-000000000002";
    private static final String GUEST = "Bearer demo-table-1";
    private static final String EMAIL = "guest@example.com";

    // Stands in for the external email service.
    private static final List<String> mails = new CopyOnWriteArrayList<>();
    private static final List<String> mailAuthorizations = new CopyOnWriteArrayList<>();
    private static volatile int mailStatus;
    private static final HttpServer mailServer = startMailServer();

    @DynamicPropertySource
    static void mailServer(DynamicPropertyRegistry registry) {
        registry.add("gig.email.url", () -> "http://127.0.0.1:" + mailServer.getAddress().getPort() + "/mail");
    }

    @Autowired private MockMvc mvc;
    @Autowired private TransactionTemplate transaction;
    @Autowired private OrderRepository orders;
    @Autowired private OrderReceiptRepository receipts;
    @Autowired private PreparationTicketRepository tickets;
    @Autowired private RoutingRuleRepository rules;
    @Autowired private PreparationStationRepository stations;
    @Autowired private ProductRepository products;
    @Autowired private CategoryRepository categories;

    private Product pasta;
    private Product water;
    private PreparationStation kitchen;
    private PreparationStation bar;

    private static HttpServer startMailServer() {
        try {
            var server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
            server.createContext("/mail", exchange -> {
                try (exchange) {
                    mailAuthorizations.add(exchange.getRequestHeaders().getFirst("Authorization"));
                    mails.add(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
                    exchange.sendResponseHeaders(mailStatus, -1);
                }
            });
            server.start();
            return server;
        } catch (IOException exception) {
            throw new IllegalStateException(exception);
        }
    }

    @AfterAll
    static void stopMailServer() {
        mailServer.stop(0);
    }

    @BeforeEach
    void setUp() throws Exception {
        String body = mvc.perform(get(TABLE + "/draft")).andReturn().getResponse().getContentAsString();
        for (String item : JsonPath.<List<String>>read(body, "$.draft.items[*].id")) {
            mvc.perform(delete(TABLE + "/draft/items/" + item)).andExpect(status().isOk());
        }
        receipts.deleteAll();
        orders.deleteAll();
        tickets.deleteAll();
        rules.deleteAllInBatch();
        stations.deleteAllInBatch();
        products.deleteAllInBatch();
        categories.deleteAllInBatch();
        mails.clear();
        mailAuthorizations.clear();
        mailStatus = 200;

        var mains = categories.save(new Category("Hauptgerichte", "mains", ACTIVE));
        var drinks = categories.save(new Category("Getränke", "drinks", ACTIVE));
        pasta = products.save(new Product("Pasta", null, new BigDecimal("12.50"), ACTIVE, true, mains));
        water = products.save(new Product("Mineralwasser", null, new BigDecimal("3.20"), ACTIVE, true, drinks));
        kitchen = stations.save(new PreparationStation("Küche", PreparationStation.Type.KITCHEN, true, true, 4));
        bar = stations.save(new PreparationStation("Schänke", PreparationStation.Type.BAR, true, true, 2));
        rules.save(new RoutingRule(kitchen, RoutingRule.TargetType.CATEGORY, mains.getId(), true));
        rules.save(new RoutingRule(bar, RoutingRule.TargetType.CATEGORY, drinks.getId(), true));
    }

    @Test
    void ordersForTheTableAndShowsTheSameOrderToStationsAndGuests() throws Exception {
        addItem(pasta, 2, "Ohne Salz");
        addItem(water, 1, "");

        String body = submit(UUID.randomUUID(), draftVersion(), null)
                .andExpect(status().isCreated())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.order.source").value("SERVICE"))
                .andExpect(jsonPath("$.order.tableName").value("Tisch 1"))
                .andExpect(jsonPath("$.order.total").value(28.20))
                .andExpect(jsonPath("$.receipt").isEmpty())
                .andReturn().getResponse().getContentAsString();
        String orderId = JsonPath.read(body, "$.order.id");

        transaction.executeWithoutResult(_ -> {
            assertThat(tickets.findAll()).hasSize(2).allSatisfy(ticket -> {
                assertThat(ticket.getOrderId()).hasToString(orderId);
                var expected = ticket.getStation().getId().equals(kitchen.getId()) ? "Pasta" : "Mineralwasser";
                assertThat(ticket.getItems()).singleElement()
                        .satisfies(item -> assertThat(item.productName()).isEqualTo(expected));
            });
            assertThat(tickets.findAll()).extracting(ticket -> ticket.getStation().getId())
                    .containsExactlyInAnyOrder(kitchen.getId(), bar.getId());
        });

        mvc.perform(get("/orders").header("Authorization", GUEST))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].id").value(orderId))
                .andExpect(jsonPath("$[0].source").value("SERVICE"))
                .andExpect(jsonPath("$[0].items[*].name", containsInAnyOrder("Pasta", "Mineralwasser")));
        mvc.perform(get("/orders/" + orderId).header("Authorization", GUEST)).andExpect(status().isOk());
        mvc.perform(get("/orders").header("Authorization", "Bearer demo-table-2"))
                .andExpect(jsonPath("$").isEmpty());
        mvc.perform(get("/orders")).andExpect(status().isUnauthorized());
        mvc.perform(get("/order-drafts/current").header("Authorization", GUEST))
                .andExpect(jsonPath("$.items").isEmpty());
        assertThat(mails).isEmpty();
    }

    @Test
    void sendsTheConfirmationOnceAndKeepsTheAddressFromTheGuestView() throws Exception {
        addItem(pasta, 2, "Ohne Salz");
        var key = UUID.randomUUID();
        String version = draftVersion();

        submit(key, version, EMAIL).andExpect(status().isCreated())
                .andExpect(jsonPath("$.receipt.email").value(EMAIL))
                .andExpect(jsonPath("$.receipt.status").value("PENDING"));
        awaitReceipt(OrderReceipt.Status.SENT);
        submit(key, version, EMAIL).andExpect(status().isOk())
                .andExpect(jsonPath("$.receipt.status").value("SENT"));

        assertThat(orders.count()).isOne();
        assertThat(tickets.count()).isOne();
        await().during(Duration.ofMillis(300)).until(() -> mails.size() == 1);
        assertThat(mailAuthorizations).containsExactly("Bearer test-token");
        String mail = mails.getFirst();
        assertThat((String) JsonPath.read(mail, "$.from")).isEqualTo("GIG <gig@example.com>");
        assertThat((String) JsonPath.read(mail, "$.to[0]")).isEqualTo(EMAIL);
        assertThat((String) JsonPath.read(mail, "$.subject")).isEqualTo("Bestellbestätigung – Tisch 1");
        assertThat(JsonPath.<String>read(mail, "$.text").replace('\u00a0', ' '))
                .contains("2 × Pasta – 25,00 €", "Notiz: Ohne Salz", "Summe: 25,00 €");

        String guestView = mvc.perform(get("/orders").header("Authorization", GUEST))
                .andReturn().getResponse().getContentAsString();
        assertThat(guestView).doesNotContain(EMAIL);
    }

    @Test
    void aFailedConfirmationIsRecordedAndLeavesTheOrderAlone() throws Exception {
        mailStatus = 503;
        addItem(pasta, 1, "");
        var key = UUID.randomUUID();
        String version = draftVersion();

        submit(key, version, EMAIL).andExpect(status().isCreated());
        awaitReceipt(OrderReceipt.Status.FAILED);

        assertThat(receipts.findAll()).singleElement()
                .satisfies(receipt -> assertThat(receipt.failure).isEqualTo("HTTP 503"));
        submit(key, version, EMAIL).andExpect(status().isOk());
        assertThat(orders.count()).isOne();
        assertThat(tickets.count()).isOne();
        mvc.perform(get(TABLE + "/orders"))
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].order.total").value(12.50))
                .andExpect(jsonPath("$[0].receipt.status").value("FAILED"));
        mvc.perform(get(OTHER_TABLE + "/orders")).andExpect(jsonPath("$").isEmpty());
    }

    @Test
    void aReceiptNeedsAValidAddress() throws Exception {
        addItem(pasta, 1, "");
        for (String invalid : List.of("", "   ", "guest", "guest@", "a".repeat(250) + "@example.com")) {
            submit(UUID.randomUUID(), draftVersion(), invalid).andExpect(status().isBadRequest());
        }
        assertNothingOrdered();
    }

    @Test
    void failedSubmissionsStoreNothingAndSendNothing() throws Exception {
        submit(UUID.randomUUID(), draftVersion(), EMAIL).andExpect(status().isUnprocessableEntity());

        addItem(water, 1, "");
        String seen = draftVersion();
        addItem(water, 1, "");
        submit(UUID.randomUUID(), seen, EMAIL)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.cart.items.length()").value(2));

        transaction.executeWithoutResult(_ -> {
            var current = stations.findById(bar.getId()).orElseThrow();
            current.update(current.getName(), current.getType(), true, false, current.getCapacity());
        });
        submit(UUID.randomUUID(), draftVersion(), EMAIL)
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.unavailableItems[0]").value("Mineralwasser"));

        String closed = "/service/tables/" + UUID.randomUUID() + "/orders";
        mvc.perform(post(closed).contentType(MediaType.APPLICATION_JSON)
                .content(body(UUID.randomUUID(), "any", null))).andExpect(status().isConflict());
        mvc.perform(get(closed)).andExpect(status().isConflict());
        assertNothingOrdered();
    }

    private void assertNothingOrdered() {
        assertThat(orders.count()).isZero();
        assertThat(tickets.count()).isZero();
        assertThat(receipts.count()).isZero();
        assertThat(mails).isEmpty();
    }

    private void awaitReceipt(OrderReceipt.Status expected) {
        await().until(() -> receipts.findAll().getFirst().status == expected);
    }

    private void addItem(Product product, int quantity, String note) throws Exception {
        mvc.perform(post(TABLE + "/draft/items").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"productId\":\"%s\",\"quantity\":%d,\"note\":\"%s\",\"extras\":[]}"
                                .formatted(product.getId(), quantity, note)))
                .andExpect(status().isCreated());
    }

    private String draftVersion() throws Exception {
        return JsonPath.read(mvc.perform(get(TABLE + "/draft")).andReturn().getResponse().getContentAsString(),
                "$.draft.version");
    }

    private ResultActions submit(UUID key, String version, String email) throws Exception {
        return mvc.perform(post(TABLE + "/orders").contentType(MediaType.APPLICATION_JSON)
                .content(body(key, version, email)));
    }

    private static String body(UUID key, String version, String email) {
        return "{\"submissionKey\":\"%s\",\"cartVersion\":\"%s\",\"receiptEmail\":%s}"
                .formatted(key, version, email == null ? "null" : "\"" + email + "\"");
    }
}
