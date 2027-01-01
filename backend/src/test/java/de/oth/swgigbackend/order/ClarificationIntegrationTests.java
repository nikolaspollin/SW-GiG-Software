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
import de.oth.swgigbackend.security.StaffUserDetails;
import de.oth.swgigbackend.security.WithManagerSession;
import de.oth.swgigbackend.staff.persistence.StaffRepository;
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
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

import java.io.IOException;
import java.math.BigDecimal;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;

import static de.oth.swgigbackend.menu.domain.LifecycleStatus.ACTIVE;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.is;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.anonymous;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** US23 and US24 (F12): service staff clarify unclear notes, optionally with a question by an AI, and guests reply. */
@SpringBootTest(properties = {"spring.datasource.url=jdbc:h2:mem:clarification-tests;DB_CLOSE_DELAY=-1",
        "gig.ai.token=test-token", "gig.ai.model=test-model", "gig.ai.reasoning-effort=none"})
@AutoConfigureMockMvc
@ActiveProfiles({"cart-demo", "demo-accounts"})
@WithManagerSession
class ClarificationIntegrationTests {
    private static final String TABLE = "/service/tables/00000000-0000-0000-0000-000000000001";
    private static final String OTHER_TABLE = "/service/tables/00000000-0000-0000-0000-000000000002";
    private static final String GUEST = "Bearer demo-table-1";
    private static final String QUESTION = "Meinen Sie wenig Chili oder gar kein Chili?";

    // Stands in for the external AI service.
    private static final List<String> prompts = new CopyOnWriteArrayList<>();
    private static final List<String> tokens = new CopyOnWriteArrayList<>();
    private static volatile int aiStatus;
    private static volatile String aiResponse;
    private static final HttpServer aiServer = startAiServer();

    @DynamicPropertySource
    static void aiServer(DynamicPropertyRegistry registry) {
        registry.add("gig.ai.url", () -> "http://127.0.0.1:" + aiServer.getAddress().getPort() + "/chat");
    }

    @Autowired private MockMvc mvc;
    @Autowired private OrderRepository orders;
    @Autowired private ClarificationRepository clarifications;
    @Autowired private AmendmentRepository amendments;
    @Autowired private PreparationTicketRepository tickets;
    @Autowired private RoutingRuleRepository rules;
    @Autowired private PreparationStationRepository stations;
    @Autowired private ProductRepository products;
    @Autowired private CategoryRepository categories;
    @Autowired private StaffRepository accounts;

    private Product pasta;

    private static HttpServer startAiServer() {
        try {
            var server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
            server.createContext("/chat", exchange -> {
                try (exchange) {
                    tokens.add(exchange.getRequestHeaders().getFirst("Authorization"));
                    prompts.add(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
                    var body = aiResponse.getBytes(StandardCharsets.UTF_8);
                    exchange.getResponseHeaders().set("Content-Type", "application/json");
                    exchange.sendResponseHeaders(aiStatus, body.length);
                    exchange.getResponseBody().write(body);
                }
            });
            server.start();
            return server;
        } catch (IOException exception) {
            throw new IllegalStateException(exception);
        }
    }

    @AfterAll
    static void stopAiServer() {
        aiServer.stop(0);
    }

    @BeforeEach
    void setUp() {
        clarifications.deleteAll();
        amendments.deleteAll();
        orders.deleteAll();
        tickets.deleteAll();
        rules.deleteAllInBatch();
        stations.deleteAll();
        products.deleteAllInBatch();
        categories.deleteAllInBatch();
        prompts.clear();
        tokens.clear();
        aiStatus = 200;
        aiResponse = answer(QUESTION);

        var mains = categories.save(new Category("Hauptgerichte", "mains", ACTIVE));
        pasta = products.save(new Product("Pasta", null, new BigDecimal("12.50"), ACTIVE, true, mains));
        var kitchen = stations.save(new PreparationStation("Küche", PreparationStation.Type.KITCHEN, true, true, 4));
        rules.save(new RoutingRule(kitchen, RoutingRule.TargetType.CATEGORY, mains.getId(), true));
    }

    @Test
    void suggestsOneQuestionFromTheNoteAndStoresNothing() throws Exception {
        String order = order(TABLE, "Nicht so scharf");
        String before = body(mvc.perform(get(TABLE + "/orders")));

        suggest(order).andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.question").value(QUESTION));

        assertThat(tokens).containsExactly("Bearer test-token");
        String prompt = prompts.getFirst();
        assertThat((String) JsonPath.read(prompt, "$.model")).isEqualTo("test-model");
        assertThat((String) JsonPath.read(prompt, "$.reasoning_effort")).isEqualTo("none");
        assertThat((String) JsonPath.read(prompt, "$.messages[0].role")).isEqualTo("system");
        assertThat((String) JsonPath.read(prompt, "$.messages[1].content"))
                .isEqualTo("Item: Pasta\nNote: Nicht so scharf");
        assertThat(prompt).doesNotContain("Tisch 1", order);
        assertThat(clarifications.count()).isZero();
        assertThat(body(mvc.perform(get(TABLE + "/orders")))).isEqualTo(before);
    }

    @Test
    void withoutTheAiServiceStaffWriteTheQuestionThemselves() throws Exception {
        String order = order(TABLE, "Nicht so scharf");
        aiStatus = 500;
        suggest(order).andExpect(status().isServiceUnavailable());
        aiStatus = 200;
        for (String unusable : List.of("not json", "{}", "{\"choices\":[]}", "{\"choices\":[null]}",
                answer("  "), answer("?".repeat(501)))) {
            aiResponse = unusable;
            suggest(order).andExpect(status().isServiceUnavailable());
        }

        create(order, " Wie scharf darf es sein? ").andExpect(status().isCreated())
                .andExpect(jsonPath("$.question").value("Wie scharf darf es sein?"));
    }

    @Test
    void staffEditAndApproveADraftBeforeItIsSent() throws Exception {
        String order = order(TABLE, "Nicht so scharf");
        String id = id(create(order, QUESTION).andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("DRAFT"))
                .andExpect(jsonPath("$.tableName").value("Tisch 1"))
                .andExpect(jsonPath("$.productName").value("Pasta"))
                .andExpect(jsonPath("$.note").value("Nicht so scharf"))
                .andExpect(jsonPath("$.author").value("Demo Service"))
                .andExpect(jsonPath("$.sentBy").isEmpty()));

        edit(id, 0, "Ganz ohne Chili?").andExpect(status().isOk());
        send(id, 0).andExpect(status().isConflict());
        edit(id, 0, "Veraltet").andExpect(status().isConflict());
        send(id, 1).andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("SENT"))
                .andExpect(jsonPath("$.question").value("Ganz ohne Chili?"))
                .andExpect(jsonPath("$.sentBy").value("Demo Service"))
                .andExpect(jsonPath("$.sentAt").isNotEmpty());

        send(id, 2).andExpect(status().isConflict());
        edit(id, 2, "Zu spät").andExpect(status().isConflict());
        mvc.perform(delete("/service/clarifications/" + id).param("version", "2")).andExpect(status().isConflict());
        mvc.perform(get(TABLE + "/orders"))
                .andExpect(jsonPath("$[0].order.items[0].note").value("Nicht so scharf"))
                .andExpect(jsonPath("$[0].order.total").value(12.50))
                .andExpect(jsonPath("$[0].amendments").isEmpty())
                .andExpect(jsonPath("$[0].clarifications[0].id").value(id));
    }

    @Test
    void onlyTheDisplayedDraftVersionCanBeDeleted() throws Exception {
        String id = id(create(order(TABLE, "Nicht so scharf"), QUESTION));
        edit(id, 0, "Ganz ohne Chili?").andExpect(status().isOk());
        String path = "/service/clarifications/" + id;
        mvc.perform(delete(path).param("version", "0")).andExpect(status().isConflict());
        mvc.perform(delete(path).param("version", "1")).andExpect(status().isNoContent());
        mvc.perform(delete(path).param("version", "1")).andExpect(status().isNotFound());
        assertThat(clarifications.count()).isZero();
    }

    @Test
    void suggestionsForADraftKeepItsNoteAfterACorrection() throws Exception {
        String order = order(TABLE, "Nicht so scharf");
        String draft = id(create(order, QUESTION));
        perform(post("/service/orders/" + order + "/amendments"), """
                {"reason":"Gastwunsch","changes":[{"itemId":"%s","quantity":1,"note":"Ohne Chili"}]}
                """.formatted(itemId(order)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("APPLIED"));

        mvc.perform(post("/service/clarifications/" + draft + "/suggestion")).andExpect(status().isOk());
        assertThat(prompts.getFirst()).contains("Nicht so scharf").doesNotContain("Ohne Chili");
    }

    @Test
    void invalidRequestsStoreNothing() throws Exception {
        String order = order(TABLE, "Nicht so scharf");
        for (String question : List.of("", "   ", "?".repeat(501))) {
            create(order, question).andExpect(status().isBadRequest());
        }
        String withoutNote = order(TABLE, "");
        suggest(withoutNote).andExpect(status().isUnprocessableEntity());
        create(withoutNote, QUESTION).andExpect(status().isUnprocessableEntity());
        perform(post("/service/orders/" + UUID.randomUUID() + "/clarifications"),
                "{\"itemId\":\"%s\",\"question\":\"?\"}".formatted(UUID.randomUUID()))
                .andExpect(status().isNotFound());
        assertThat(clarifications.count()).isZero();
        assertThat(prompts).isEmpty();
    }

    @Test
    void onlyServiceAndManagersClarifyOrders() throws Exception {
        String order = order(TABLE, "Nicht so scharf");
        String url = "/service/orders/" + order + "/clarifications/suggestion";
        String input = "{\"itemId\":\"%s\"}".formatted(itemId(order));
        for (String role : List.of("kitchen", "bar")) {
            mvc.perform(post(url).with(staff(role)).contentType(MediaType.APPLICATION_JSON).content(input))
                    .andExpect(status().isForbidden());
            mvc.perform(get("/service/clarifications").with(staff(role))).andExpect(status().isForbidden());
        }
        mvc.perform(get("/service/clarifications").with(anonymous())).andExpect(status().isUnauthorized());
        assertThat(prompts).isEmpty();
    }

    @Test
    void searchesByTableStatusAndDate() throws Exception {
        String first = id(create(order(TABLE, "Nicht so scharf"), QUESTION));
        String second = id(create(order(OTHER_TABLE, "Etwas anders"), "Was genau?"));
        send(second, 0).andExpect(status().isOk());

        assertFound("", second, first);
        assertFound("sort=createdAt,asc", first, second);
        assertFound("tableName=tisch 2", second);
        assertFound("status=DRAFT", first);
        assertFound("until=" + Instant.now().plusSeconds(60), second, first);
        assertFound("from=" + Instant.now().plusSeconds(60));
        mvc.perform(get("/service/clarifications?sort=question")).andExpect(status().isBadRequest());
    }

    @Test
    void guestsReplyUntilStaffConfirmAndTheOrderStaysUnchanged() throws Exception {
        String order = order(TABLE, "Nicht so scharf");
        String id = id(create(order, QUESTION));
        guestOrders(GUEST).andExpect(jsonPath("$[0].clarifications").isEmpty());
        reply(GUEST, id, 0, "Zu früh").andExpect(status().isNotFound());
        send(id, 0).andExpect(status().isOk());

        guestOrders(GUEST)
                .andExpect(jsonPath("$[0].id").value(order))
                .andExpect(jsonPath("$[0].status").value("IN_PROGRESS"))
                .andExpect(jsonPath("$[0].clarifications[0].question").value(QUESTION))
                .andExpect(jsonPath("$[0].clarifications[0].status").value("SENT"));
        confirm(id, 1).andExpect(status().isConflict());

        reply(GUEST, id, 1, " Gar kein Chili ").andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.status").value("ANSWERED"))
                .andExpect(jsonPath("$.reply").value("Gar kein Chili"));
        // Another guest of the table still sees the question without the reply.
        reply(GUEST, id, 1, "Wenig Chili").andExpect(status().isConflict());
        reply(GUEST, id, 2, "Doch wenig Chili").andExpect(status().isOk());

        // Staff only confirm the reply they have seen.
        confirm(id, 2).andExpect(status().isConflict());
        assertFound("status=ANSWERED", id);
        confirm(id, 3).andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("CONFIRMED"))
                .andExpect(jsonPath("$.reply").value("Doch wenig Chili"))
                .andExpect(jsonPath("$.repliedAt").isNotEmpty())
                .andExpect(jsonPath("$.confirmedBy").value("Demo Service"))
                .andExpect(jsonPath("$.confirmedAt").isNotEmpty());
        reply(GUEST, id, 4, "Zu spät").andExpect(status().isConflict());
        confirm(id, 4).andExpect(status().isConflict());

        guestOrders(GUEST)
                .andExpect(jsonPath("$[0].items[0].note").value("Nicht so scharf"))
                .andExpect(jsonPath("$[0].total").value(12.50))
                .andExpect(jsonPath("$[0].amendments").isEmpty())
                .andExpect(jsonPath("$[0].clarifications[0].reply").value("Doch wenig Chili"));
        assertThat(amendments.count()).isZero();
    }

    @Test
    void guestsOnlyReplyToQuestionsOfTheirTable() throws Exception {
        String id = id(create(order(TABLE, "Nicht so scharf"), QUESTION));
        send(id, 0).andExpect(status().isOk());

        reply("Bearer demo-table-2", id, 1, "Fremd").andExpect(status().isNotFound());
        reply("Bearer unknown", id, 1, "Fremd").andExpect(status().isUnauthorized());
        guestOrders("Bearer demo-table-2").andExpect(jsonPath("$").isEmpty());
        for (String text : List.of("", "   ", "a".repeat(501))) {
            reply(GUEST, id, 1, text).andExpect(status().isBadRequest());
        }
        for (String role : List.of("kitchen", "bar")) {
            mvc.perform(post("/service/clarifications/" + id + "/confirmation").with(staff(role))
                            .contentType(MediaType.APPLICATION_JSON).content("{\"version\":1}"))
                    .andExpect(status().isForbidden());
        }
    }

    @Test
    void theHistoryShowsStatusAndCorrectionsWithoutInternalDetails() throws Exception {
        String order = order(TABLE, "Nicht so scharf");
        perform(post("/service/orders/" + order + "/amendments"), """
                {"reason":"Interner Grund","changes":[{"itemId":"%s","quantity":2,"note":"Ohne Chili"}]}
                """.formatted(itemId(order))).andExpect(status().isCreated());
        send(id(create(order, QUESTION)), 0).andExpect(status().isOk());
        String single = body(mvc.perform(get("/orders/" + order).with(anonymous()).header("Authorization", GUEST))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].quantity").value(2))
                .andExpect(jsonPath("$.amendments[0].status").value("APPLIED"))
                .andExpect(jsonPath("$.amendments[0].changes[0].previousQuantity").value(1))
                .andExpect(jsonPath("$.amendments[0].changes[0].note").value("Ohne Chili")));
        assertThat(single).doesNotContain("Interner Grund", "Demo Service");

        var ticket = tickets.findAll().getFirst();
        ticket.cancel("Küche geschlossen");
        tickets.save(ticket);
        guestOrders(GUEST).andExpect(jsonPath("$[0].status").value("CANCELLED"));
    }

    private void assertFound(String query, String... ids) throws Exception {
        mvc.perform(get("/service/clarifications?" + query)).andExpect(status().isOk())
                .andExpect(jsonPath("$.content[*].id", is(List.of(ids))));
    }

    private String order(String table, String note) throws Exception {
        mvc.perform(post(table + "/draft/items").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"productId\":\"%s\",\"quantity\":1,\"note\":\"%s\",\"extras\":[]}"
                                .formatted(pasta.getId(), note)))
                .andExpect(status().isCreated());
        String version = JsonPath.read(body(mvc.perform(get(table + "/draft"))), "$.draft.version");
        return JsonPath.read(body(mvc.perform(post(table + "/orders").contentType(MediaType.APPLICATION_JSON)
                .content("{\"submissionKey\":\"%s\",\"cartVersion\":\"%s\"}".formatted(UUID.randomUUID(), version)))
                .andExpect(status().isCreated())), "$.order.id");
    }

    private String itemId(String order) throws Exception {
        for (String table : List.of(TABLE, OTHER_TABLE)) {
            List<String> ids = JsonPath.read(body(mvc.perform(get(table + "/orders"))),
                    "$[?(@.order.id=='%s')].order.items[0].id".formatted(order));
            if (!ids.isEmpty()) return ids.getFirst();
        }
        throw new AssertionError("Order not found: " + order);
    }

    private ResultActions suggest(String order) throws Exception {
        return perform(post("/service/orders/" + order + "/clarifications/suggestion"),
                "{\"itemId\":\"%s\"}".formatted(itemId(order)));
    }

    private ResultActions create(String order, String question) throws Exception {
        return perform(post("/service/orders/" + order + "/clarifications"),
                "{\"itemId\":\"%s\",\"question\":\"%s\"}".formatted(itemId(order), question));
    }

    private ResultActions edit(String id, long version, String question) throws Exception {
        return perform(put("/service/clarifications/" + id),
                "{\"version\":%d,\"question\":\"%s\"}".formatted(version, question));
    }

    private ResultActions send(String id, long version) throws Exception {
        return perform(post("/service/clarifications/" + id + "/send"), "{\"version\":%d}".formatted(version));
    }

    private ResultActions confirm(String id, long version) throws Exception {
        return perform(post("/service/clarifications/" + id + "/confirmation"),
                "{\"version\":%d}".formatted(version));
    }

    private ResultActions reply(String token, String id, long version, String text) throws Exception {
        return mvc.perform(put("/orders/clarifications/" + id + "/reply").with(anonymous())
                .header("Authorization", token).contentType(MediaType.APPLICATION_JSON)
                .content("{\"version\":%d,\"reply\":\"%s\"}".formatted(version, text)));
    }

    private ResultActions guestOrders(String token) throws Exception {
        return mvc.perform(get("/orders").with(anonymous()).header("Authorization", token))
                .andExpect(status().isOk());
    }

    private ResultActions perform(MockHttpServletRequestBuilder request, String content) throws Exception {
        return mvc.perform(request.with(staff("service")).contentType(MediaType.APPLICATION_JSON).content(content));
    }

    private RequestPostProcessor staff(String role) {
        return user(new StaffUserDetails(accounts.findByEmail(role + "@gig.local").orElseThrow()));
    }

    // Real services send more fields than the ones we read.
    private static String answer(String question) {
        return "{\"id\":\"1\",\"choices\":[{\"index\":0,\"message\":{\"role\":\"assistant\",\"content\":\"%s\"}}]}"
                .formatted(question);
    }

    private static String body(ResultActions result) throws Exception {
        return result.andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
    }

    private static String id(ResultActions result) throws Exception {
        return JsonPath.read(body(result), "$.id");
    }
}
