package de.oth.swgigbackend.report;

import com.jayway.jsonpath.JsonPath;
import com.sun.net.httpserver.HttpServer;
import de.oth.swgigbackend.order.OrderSource;
import de.oth.swgigbackend.order.OrderTestData;
import de.oth.swgigbackend.order.OrderTestData.AmendmentState;
import de.oth.swgigbackend.report.persistence.ReportAiSummaryRepository;
import de.oth.swgigbackend.report.persistence.ReportSnapshotRepository;
import de.oth.swgigbackend.report.persistence.SavedReportRepository;
import de.oth.swgigbackend.security.StaffUserDetails;
import de.oth.swgigbackend.security.WithManagerSession;
import de.oth.swgigbackend.staff.persistence.StaffRepository;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;

import static de.oth.swgigbackend.order.OrderTestData.extra;
import static de.oth.swgigbackend.order.OrderTestData.item;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.closeTo;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.anonymous;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** US39 (F20): managers create, edit, search and approve AI summaries of saved reports. */
@SpringBootTest(properties = {"spring.datasource.url=jdbc:h2:mem:report-summary-tests;DB_CLOSE_DELAY=-1",
        "gig.ai.token=test-token", "gig.ai.model=test-model", "gig.ai.reasoning-effort="})
@AutoConfigureMockMvc
@ActiveProfiles({"cart-demo", "demo-data", "demo-accounts"})
@WithManagerSession
class ReportSummaryIntegrationTests {
    private static final UUID TABLE_ONE = new UUID(0, 1);
    private static final UUID TABLE_TWO = new UUID(0, 2);
    private static final String VALID_SUMMARY = """
            Im Zeitraum 10.12.2026 gab es 2 Bestellungen, beide per QR-Code (100 %). Die durchschnittliche Zeit
            bis zur Bestellung lag bei 8,0 s. Käse wurde 3× in 2 Bestellungen gewählt. Es gab 1 Korrektur.
            """.strip();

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
    @Autowired private JsonMapper json;
    @Autowired private EntityManager entityManager;
    @Autowired private TransactionTemplate transaction;
    @Autowired private SavedReportRepository reports;
    @Autowired private ReportAiSummaryRepository summaries;
    @Autowired private ReportSnapshotRepository snapshots;
    @Autowired private StaffRepository accounts;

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
        summaries.deleteAll();
        snapshots.deleteAll();
        reports.deleteAll();
        transaction.executeWithoutResult(_ -> OrderTestData.deleteAllOrders(entityManager));
        prompts.clear();
        tokens.clear();
        aiStatus = 200;
        aiResponse = answer(VALID_SUMMARY);
    }

    @Test
    void createsDraftFromAggregatedMetricsAndStoresSnapshot() throws Exception {
        seedOrders();
        String reportId = createReport(" Abendvergleich ", "2026-12-10", "2026-12-10",
                "[{\"field\":\"TABLE\",\"value\":\"Tisch 1\"}]");
        String before = body(mvc.perform(get("/reports/" + reportId)).andExpect(status().isOk()));

        String created = body(generate(reportId).andExpect(status().isCreated())
                .andExpect(header().string("Cache-Control", containsString("no-store")))
                .andExpect(header().string("Location", containsString("/report-summaries/")))
                .andExpect(jsonPath("$.status").value("DRAFT"))
                .andExpect(jsonPath("$.promptVersion").value("report-summary-v1"))
                .andExpect(jsonPath("$.text").value(VALID_SUMMARY))
                .andExpect(jsonPath("$.reportId").value(reportId))
                .andExpect(jsonPath("$.reportName").value("Abendvergleich"))
                .andExpect(jsonPath("$.version").value(0))
                .andExpect(jsonPath("$.approvedAt").value(nullValue()))
                .andExpect(jsonPath("$.snapshot.fromDate").value("2026-12-10"))
                .andExpect(jsonPath("$.snapshot.untilDate").value("2026-12-10"))
                .andExpect(jsonPath("$.snapshot.reportVersion").value(0))
                .andExpect(jsonPath("$.snapshot.filters[0].field").value("TABLE"))
                .andExpect(jsonPath("$.snapshot.filters[0].value").value("Tisch 1"))
                .andExpect(jsonPath("$.snapshot.metrics.orderCount").value(2))
                .andExpect(jsonPath("$.snapshot.metrics.qrOrders").value(2))
                .andExpect(jsonPath("$.snapshot.metrics.serviceOrders").value(0))
                .andExpect(jsonPath("$.snapshot.metrics.qrShare").value(closeTo(1.0, 0.0001)))
                .andExpect(jsonPath("$.snapshot.metrics.timedOrderCount").value(2))
                .andExpect(jsonPath("$.snapshot.metrics.averageDraftToSubmissionSeconds").value(closeTo(8.0, 0.0001)))
                .andExpect(jsonPath("$.snapshot.metrics.commonExtras[0].name").value("Käse"))
                .andExpect(jsonPath("$.snapshot.metrics.commonExtras[0].quantity").value(3))
                .andExpect(jsonPath("$.snapshot.metrics.commonExtras[0].orders").value(2))
                .andExpect(jsonPath("$.snapshot.metrics.commonExtras[1].name").value("Sahne"))
                .andExpect(jsonPath("$.snapshot.metrics.amendmentCount").value(1))
                .andExpect(jsonPath("$.snapshot.metrics.amendmentsByStatus[0].status").value("APPLIED")));
        String summaryId = JsonPath.read(created, "$.id");
        mvc.perform(get("/report-summaries/" + summaryId))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, containsString("no-store")))
                .andExpect(jsonPath("$.id").value(summaryId));

        assertThat(tokens).containsExactly("Bearer test-token");
        String request = prompts.getFirst();
        assertThat((String) JsonPath.read(request, "$.model")).isEqualTo("test-model");
        assertThat(request).doesNotContain("reasoning_effort");
        assertThat((String) JsonPath.read(request, "$.messages[0].role")).isEqualTo("system");
        String payload = JsonPath.read(request, "$.messages[1].content");
        assertThat(JsonPath.<Integer>read(payload, "$.orderCount")).isEqualTo(2);
        assertThat(JsonPath.<Integer>read(payload, "$.qrOrders")).isEqualTo(2);
        assertThat(JsonPath.<Integer>read(payload, "$.serviceOrders")).isEqualTo(0);
        assertThat(JsonPath.<Integer>read(payload, "$.qrSharePercent")).isEqualTo(100);
        assertThat(JsonPath.<Integer>read(payload, "$.timedOrderCount")).isEqualTo(2);
        assertThat(JsonPath.<Double>read(payload, "$.averageTimeSeconds")).isEqualTo(8.0);
        assertThat((String) JsonPath.read(payload, "$.commonExtras[0].name")).isEqualTo("Käse");
        assertThat(JsonPath.<Integer>read(payload, "$.commonExtras[0].quantity")).isEqualTo(3);
        assertThat(JsonPath.<Integer>read(payload, "$.commonExtras[0].orders")).isEqualTo(2);
        assertThat((String) JsonPath.read(payload, "$.amendmentsByStatus[0].status")).isEqualTo("APPLIED");
        assertThat(JsonPath.<Boolean>read(payload, "$.filteredByTable")).isTrue();
        assertThat(JsonPath.<Object>read(payload, "$.filteredBySource")).isNull();
        assertThat(payload).doesNotContain("Abendvergleich", "Demo Manager", "Tisch 1", "manager@", "gig.local");
        assertThat(request).doesNotContain("Abendvergleich", "Demo Manager", "Tisch 1", "manager@", "gig.local");

        assertThat(summaries.count()).isEqualTo(1);
        assertThat(snapshots.count()).isEqualTo(1);
        String after = body(mvc.perform(get("/reports/" + reportId)).andExpect(status().isOk()));
        assertThat(JsonPath.<Integer>read(after, "$.report.version"))
                .isEqualTo(JsonPath.<Integer>read(before, "$.report.version"));
        assertThat((String) JsonPath.read(after, "$.report.updatedAt"))
                .isEqualTo((String) JsonPath.read(before, "$.report.updatedAt"));
    }

    @Test
    void aiFailuresStoreNothingAndReportStaysUsable() throws Exception {
        String reportId = createReport("Leer", "2020-01-01", "2020-01-31", "[]");
        aiStatus = 500;
        generate(reportId).andExpect(status().isServiceUnavailable())
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, containsString("no-store")))
                .andExpect(jsonPath("$.detail").value(
                        "Die KI-Zusammenfassung ist derzeit nicht verfügbar. Die Auswertung bleibt unverändert."));
        aiStatus = 200;
        for (String unusable : List.of("{}", "not json", answer("   "), answer("x".repeat(4001)))) {
            aiResponse = unusable;
            generate(reportId).andExpect(status().isServiceUnavailable());
        }
        assertThat(summaries.count()).isZero();
        assertThat(snapshots.count()).isZero();
        mvc.perform(get("/reports/" + reportId)).andExpect(status().isOk())
                .andExpect(jsonPath("$.report.name").value("Leer"));

        aiResponse = answer("Keine Bestellungen im Zeitraum.");
        generate(reportId).andExpect(status().isCreated());
        assertThat(summaries.count()).isEqualTo(1);
    }

    @Test
    void datePartsAreNotOrderCounts() throws Exception {
        String reportId = createReport("Leer", "2020-12-01", "2020-12-31", "[]");
        aiResponse = answer("Im Zeitraum 01.12.2020 bis 31.12.2020 gab es 12 Bestellungen.");
        String summaryId = id(generate(reportId).andExpect(status().isCreated())
                .andExpect(jsonPath("$.snapshot.metrics.orderCount").value(0)));

        approve(summaryId, 0).andExpect(status().isConflict())
                .andExpect(jsonPath("$.detail", containsString("12")));
    }

    @Test
    void editsDraftChecksNumbersAndApproves() throws Exception {
        seedOrders();
        String reportId = createReport("Prüfung", "2026-12-10", "2026-12-10",
                "[{\"field\":\"TABLE\",\"value\":\"Tisch 1\"}]");
        String summaryId = id(generate(reportId).andExpect(status().isCreated()));

        edit(summaryId, 0, "Im Zeitraum gab es 2 Bestellungen bei 99 %.")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.version").value(1))
                .andExpect(jsonPath("$.status").value("DRAFT"));
        approve(summaryId, 1).andExpect(status().isConflict())
                .andExpect(jsonPath("$.detail", containsString("passt nicht zu den Kennzahlen")))
                .andExpect(jsonPath("$.detail", containsString("99 %")));
        mvc.perform(get("/report-summaries/" + summaryId))
                .andExpect(jsonPath("$.status").value("DRAFT"))
                .andExpect(jsonPath("$.version").value(1));
        approve(summaryId, 0).andExpect(status().isConflict())
                .andExpect(jsonPath("$.detail", containsString("inzwischen geändert")));
        edit(summaryId, 0, VALID_SUMMARY).andExpect(status().isConflict());

        edit(summaryId, 1, VALID_SUMMARY).andExpect(status().isOk())
                .andExpect(jsonPath("$.version").value(2));
        approve(summaryId, 2).andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("APPROVED"))
                .andExpect(jsonPath("$.approvedAt").isNotEmpty());
        approve(summaryId, 3).andExpect(status().isConflict())
                .andExpect(jsonPath("$.detail").value("Die Zusammenfassung wurde bereits freigegeben."));
        edit(summaryId, 3, VALID_SUMMARY).andExpect(status().isConflict())
                .andExpect(jsonPath("$.detail").value("Freigegebene Zusammenfassungen können nicht mehr bearbeitet werden."));

        mvc.perform(delete("/report-summaries/" + summaryId).param("version", "2"))
                .andExpect(status().isConflict());
        mvc.perform(delete("/report-summaries/" + summaryId).param("version", "3"))
                .andExpect(status().isNoContent());
        mvc.perform(get("/report-summaries/" + summaryId))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.detail").value("Die Zusammenfassung wurde nicht gefunden."));
        assertThat(summaries.count()).isZero();
        assertThat(snapshots.count()).isZero();
    }

    @Test
    void rejectsInvalidInputAndUnknownIds() throws Exception {
        String reportId = createReport("Fehler", "2020-01-01", "2020-01-31", "[]");
        String summaryId = id(generate(reportId).andExpect(status().isCreated()));

        edit(summaryId, 0, "   ").andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value("Bitte prüfe deine Eingaben."));
        edit(summaryId, 0, "x".repeat(4001)).andExpect(status().isBadRequest());
        perform(put("/report-summaries/" + summaryId), "{\"text\":\"Ohne Version\"}")
                .andExpect(status().isBadRequest());
        perform(post("/report-summaries/" + summaryId + "/approve"), "{}")
                .andExpect(status().isBadRequest());
        mvc.perform(get("/report-summaries/not-a-uuid")).andExpect(status().isBadRequest());
        mvc.perform(post("/reports/not-a-uuid/summaries").with(staff("MANAGER")))
                .andExpect(status().isBadRequest());
        for (String url : List.of("/report-summaries/" + UUID.randomUUID(),
                "/reports/" + UUID.randomUUID() + "/summaries")) {
            if (url.endsWith("/summaries")) {
                mvc.perform(post(url).with(staff("MANAGER"))).andExpect(status().isNotFound())
                        .andExpect(jsonPath("$.detail").value("Die Auswertung wurde nicht gefunden."));
            } else {
                mvc.perform(get(url)).andExpect(status().isNotFound())
                        .andExpect(jsonPath("$.detail").value("Die Zusammenfassung wurde nicht gefunden."));
            }
        }
        String unknown = UUID.randomUUID().toString();
        perform(put("/report-summaries/" + unknown), "{\"version\":0,\"text\":\"Text\"}")
                .andExpect(status().isNotFound());
        perform(post("/report-summaries/" + unknown + "/approve"), "{\"version\":0}")
                .andExpect(status().isNotFound());
        mvc.perform(delete("/report-summaries/" + unknown)).andExpect(status().isNotFound());
        assertThat(summaries.count()).isEqualTo(1);
        assertThat(prompts).hasSize(1);
    }

    @Test
    void searchesByReportStatusAndTextWithPaging() throws Exception {
        String firstReport = createReport("Erster", "2020-01-01", "2020-01-31", "[]");
        String secondReport = createReport("Zweiter", "2020-02-01", "2020-02-29", "[]");
        String first = id(generate(firstReport).andExpect(status().isCreated()));
        aiResponse = answer("Zweiter Entwurf für die Küche ohne Zahlen.");
        String second = id(generate(secondReport).andExpect(status().isCreated()));
        approve(second, 0).andExpect(status().isOk());

        mvc.perform(get("/report-summaries").param("reportId", firstReport))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.page.totalElements").value(1))
                .andExpect(jsonPath("$.content[0].id").value(first));
        mvc.perform(get("/report-summaries").param("reportId", secondReport).param("status", "APPROVED"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].id").value(second));
        mvc.perform(get("/report-summaries").param("query", "KÜCHE"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.page.totalElements").value(1))
                .andExpect(jsonPath("$.content[0].id").value(second));
        mvc.perform(get("/report-summaries").param("query", "Zweiter"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].id").value(second));
        mvc.perform(get("/report-summaries").param("sort", "createdAt,asc"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.page.totalElements").value(2));
        mvc.perform(get("/report-summaries").param("size", "1").param("page", "1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.page.totalPages").value(2))
                .andExpect(jsonPath("$.content.length()").value(1));
        mvc.perform(get("/report-summaries").param("reportId", UUID.randomUUID().toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.page.totalElements").value(0));

        mvc.perform(get("/report-summaries").param("sort", "text,asc"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail")
                        .value("Zusammenfassungen lassen sich nach createdAt oder updatedAt sortieren."));
        mvc.perform(get("/report-summaries").param("size", "51"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value("Pro Seite sind höchstens 50 Zusammenfassungen erlaubt."));
        mvc.perform(get("/report-summaries").param("reportId", "not-a-uuid"))
                .andExpect(status().isBadRequest());
        mvc.perform(get("/report-summaries").param("status", "DONE"))
                .andExpect(status().isBadRequest());
        mvc.perform(get("/report-summaries").param("query", "x".repeat(121)))
                .andExpect(status().isBadRequest());
    }

    @Test
    void reportChangesDoNotChangeExistingSnapshots() throws Exception {
        seedOrders();
        String reportId = createReport("Alt", "2026-12-10", "2026-12-10",
                "[{\"field\":\"TABLE\",\"value\":\"Tisch 1\"}]");
        String summaryId = id(generate(reportId).andExpect(status().isCreated()));

        mvc.perform(put("/reports/" + reportId).with(staff("MANAGER")).contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"version":0,"name":"Neu","fromDate":"2020-01-01","untilDate":"2020-01-31","filters":[]}"""))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.version").value(1));

        mvc.perform(get("/report-summaries/" + summaryId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.snapshot.reportVersion").value(0))
                .andExpect(jsonPath("$.snapshot.fromDate").value("2026-12-10"))
                .andExpect(jsonPath("$.snapshot.metrics.orderCount").value(2));
        approve(summaryId, 0).andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("APPROVED"));

        String newer = body(generate(reportId).andExpect(status().isCreated())
                .andExpect(jsonPath("$.snapshot.reportVersion").value(1))
                .andExpect(jsonPath("$.snapshot.fromDate").value("2020-01-01"))
                .andExpect(jsonPath("$.snapshot.metrics.orderCount").value(0)));
        assertThat((String) JsonPath.read(newer, "$.id")).isNotEqualTo(summaryId);
    }

    @Test
    void deletingReportRemovesItsSummariesAndSnapshots() throws Exception {
        String reportId = createReport("Löschen", "2020-01-01", "2020-01-31", "[]");
        String summaryId = id(generate(reportId).andExpect(status().isCreated()));

        mvc.perform(delete("/reports/" + reportId)).andExpect(status().isNoContent());

        mvc.perform(get("/report-summaries/" + summaryId)).andExpect(status().isNotFound());
        assertThat(summaries.count()).isZero();
        assertThat(snapshots.count()).isZero();
    }

    @Test
    void onlyManagersMayUseSummaries() throws Exception {
        String reportId = createReport("Rechte", "2020-01-01", "2020-01-31", "[]");
        String summaryId = id(generate(reportId).andExpect(status().isCreated()));
        assertThat(prompts).hasSize(1);

        mvc.perform(get("/report-summaries").with(anonymous()))
                .andExpect(status().isUnauthorized())
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, containsString("no-store")));
        mvc.perform(get("/report-summaries/" + summaryId).with(anonymous()))
                .andExpect(status().isUnauthorized());
        for (String role : List.of("SERVICE", "KITCHEN", "BAR")) {
            mvc.perform(post("/reports/" + reportId + "/summaries").with(staff(role)))
                    .andExpect(status().isForbidden());
            mvc.perform(get("/report-summaries").with(staff(role))).andExpect(status().isForbidden());
            mvc.perform(get("/report-summaries/" + summaryId).with(staff(role)))
                    .andExpect(status().isForbidden());
            mvc.perform(put("/report-summaries/" + summaryId).with(staff(role))
                            .contentType(MediaType.APPLICATION_JSON).content("{\"version\":0,\"text\":\"Fremd\"}"))
                    .andExpect(status().isForbidden());
            mvc.perform(post("/report-summaries/" + summaryId + "/approve").with(staff(role))
                            .contentType(MediaType.APPLICATION_JSON).content("{\"version\":0}"))
                    .andExpect(status().isForbidden());
            mvc.perform(delete("/report-summaries/" + summaryId).with(staff(role)))
                    .andExpect(status().isForbidden());
        }
        assertThat(prompts).hasSize(1);
        mvc.perform(get("/report-summaries/" + summaryId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("DRAFT"))
                .andExpect(jsonPath("$.text").value(VALID_SUMMARY));
    }

    private void seedOrders() {
        UUID qrOne = transaction.execute(_ -> OrderTestData.saveOrder(entityManager, OrderSource.QR, "Tisch 1",
                TABLE_ONE, at("2026-12-10T11:59:50Z"), at("2026-12-10T12:00:00Z"),
                item("Pasta", 2, extra("Käse", 1), extra("Sahne", 1))));
        transaction.executeWithoutResult(_ -> {
            OrderTestData.saveOrder(entityManager, OrderSource.QR, "Tisch 1", TABLE_ONE,
                    at("2026-12-10T11:59:54Z"), at("2026-12-10T12:00:00Z"), item("Pasta", 1, extra("Käse", 1)));
            OrderTestData.saveOrder(entityManager, OrderSource.SERVICE, "Tisch 2", TABLE_TWO, null,
                    at("2026-12-10T12:30:00Z"), item("Pizza", 1, extra("Käse", 1)));
            OrderTestData.saveAmendment(entityManager, qrOne, AmendmentState.APPLIED, at("2026-12-10T13:00:00Z"));
        });
    }

    private String createReport(String name, String fromDate, String untilDate, String filters) throws Exception {
        return JsonPath.read(body(mvc.perform(post("/reports").with(staff("MANAGER"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"name":"%s","fromDate":"%s","untilDate":"%s","filters":%s}"""
                                .formatted(name, fromDate, untilDate, filters)))
                .andExpect(status().isCreated())), "$.id");
    }

    private ResultActions generate(String reportId) throws Exception {
        return mvc.perform(post("/reports/" + reportId + "/summaries").with(staff("MANAGER")));
    }

    private ResultActions edit(String summaryId, long version, String text) throws Exception {
        return perform(put("/report-summaries/" + summaryId), json.writeValueAsString(Map.of(
                "version", version, "text", text)));
    }

    private ResultActions approve(String summaryId, long version) throws Exception {
        return perform(post("/report-summaries/" + summaryId + "/approve"),
                json.writeValueAsString(Map.of("version", version)));
    }

    private ResultActions perform(MockHttpServletRequestBuilder request, String content) throws Exception {
        return mvc.perform(request.with(staff("MANAGER")).contentType(MediaType.APPLICATION_JSON).content(content));
    }

    private RequestPostProcessor staff(String role) {
        return user(new StaffUserDetails(accounts.findByEmail(role.toLowerCase() + "@gig.local").orElseThrow()));
    }

    private String answer(String content) {
        return json.writeValueAsString(Map.of("id", "1",
                "choices", List.of(Map.of("index", 0, "message", Map.of("role", "assistant", "content", content)))));
    }

    private static Instant at(String isoInstant) {
        return Instant.parse(isoInstant);
    }

    private static String body(ResultActions result) throws Exception {
        return result.andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
    }

    private static String id(ResultActions result) throws Exception {
        return JsonPath.read(body(result), "$.id");
    }
}
