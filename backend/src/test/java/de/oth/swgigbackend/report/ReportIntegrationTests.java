package de.oth.swgigbackend.report;

import com.jayway.jsonpath.JsonPath;
import de.oth.swgigbackend.order.OrderSource;
import de.oth.swgigbackend.order.OrderTestData;
import de.oth.swgigbackend.order.OrderTestData.AmendmentState;
import de.oth.swgigbackend.order.OrderTestData.ItemLine;
import de.oth.swgigbackend.product.persistence.ProductRepository;
import de.oth.swgigbackend.report.persistence.SavedReportRepository;
import de.oth.swgigbackend.security.StaffUserDetails;
import de.oth.swgigbackend.security.WithManagerSession;
import de.oth.swgigbackend.staff.persistence.StaffRepository;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.UUID;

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

/** US33 (F17): managers save operational reports and see KPIs calculated from orders and amendments. */
@SpringBootTest(properties = "spring.datasource.url=jdbc:h2:mem:report-tests;DB_CLOSE_DELAY=-1")
@AutoConfigureMockMvc
@ActiveProfiles({"cart-demo", "demo-data", "demo-accounts"})
@WithManagerSession
class ReportIntegrationTests {
    private static final ZoneId BERLIN = ZoneId.of("Europe/Berlin");
    private static final UUID TABLE_ONE = new UUID(0, 1);
    private static final UUID TABLE_TWO = new UUID(0, 2);

    @Autowired private MockMvc mvc;
    @Autowired private EntityManager entityManager;
    @Autowired private TransactionTemplate transaction;
    @Autowired private SavedReportRepository reports;
    @Autowired private StaffRepository accounts;
    @Autowired private ProductRepository products;

    @BeforeEach
    void setUp() {
        reports.deleteAll();
        transaction.executeWithoutResult(_ -> OrderTestData.deleteAllOrders(entityManager));
    }

    @Test
    void createsSearchesEditsAndDeletesReports() throws Exception {
        String first = JsonPath.read(body(create(" Abendvergleich ", "2020-01-01", "2020-01-31",
                "[{\"field\":\"TABLE\",\"value\":\" Tisch 1 \"}]")
                .andExpect(status().isCreated())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.name").value("Abendvergleich"))
                .andExpect(jsonPath("$.fromDate").value("2020-01-01"))
                .andExpect(jsonPath("$.untilDate").value("2020-01-31"))
                .andExpect(jsonPath("$.filters[0].field").value("TABLE"))
                .andExpect(jsonPath("$.filters[0].value").value("Tisch 1"))
                .andExpect(jsonPath("$.ownerName").value("Demo Manager"))
                .andExpect(jsonPath("$.version").value(0))), "$.id");
        create("Mittagsvergleich", "2020-02-01", "2020-02-29", "[]").andExpect(status().isCreated())
                .andExpect(jsonPath("$.filters.length()").value(0));

        mvc.perform(get("/reports?name=abend"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.page.totalElements").value(1))
                .andExpect(jsonPath("$.content[0].id").value(first));
        assertThat(names(mvc.perform(get("/reports?sort=name,asc")).andExpect(status().isOk())))
                .containsExactly("Abendvergleich", "Mittagsvergleich");
        assertThat(names(mvc.perform(get("/reports?sort=name,desc")).andExpect(status().isOk())))
                .containsExactly("Mittagsvergleich", "Abendvergleich");
        mvc.perform(get("/reports?sort=name,asc&size=1&page=1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.page.totalPages").value(2));
        assertThat(names(mvc.perform(get("/reports?sort=name,asc&size=1&page=1")).andExpect(status().isOk())))
                .containsExactly("Mittagsvergleich");

        String detail = body(mvc.perform(get("/reports/" + first)).andExpect(status().isOk()));
        assertThat(JsonPath.<String>read(detail, "$.report.name")).isEqualTo("Abendvergleich");
        assertThat(JsonPath.<Integer>read(detail, "$.metrics.orderCount")).isZero();
        assertThat(JsonPath.<Object>read(detail, "$.metrics.qrShare")).isNull();
        assertThat(JsonPath.<Object>read(detail, "$.metrics.averageDraftToSubmissionSeconds")).isNull();
        assertThat(JsonPath.<List<Object>>read(detail, "$.metrics.commonExtras")).isEmpty();
        assertThat(JsonPath.<Integer>read(detail, "$.metrics.amendmentCount")).isZero();
        assertThat(JsonPath.<List<Object>>read(detail, "$.metrics.amendmentsByStatus")).isEmpty();

        String update = """
                {"version":0,"name":"Abendvergleich Q1","fromDate":"2020-02-01","untilDate":"2020-02-29",
                 "filters":[{"field":"SOURCE","value":"SERVICE"}]}""";
        mvc.perform(put("/reports/" + first).contentType(MediaType.APPLICATION_JSON).content(update))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("Abendvergleich Q1"))
                .andExpect(jsonPath("$.version").value(1))
                .andExpect(jsonPath("$.filters[0].field").value("SOURCE"))
                .andExpect(jsonPath("$.filters[0].value").value("SERVICE"))
                .andExpect(jsonPath("$.ownerName").value("Demo Manager"));
        mvc.perform(put("/reports/" + first).contentType(MediaType.APPLICATION_JSON).content(update))
                .andExpect(status().isConflict())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.detail", containsString("inzwischen geändert")));

        mvc.perform(delete("/reports/" + first)).andExpect(status().isNoContent());
        mvc.perform(get("/reports/" + first))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.detail").value("Die Auswertung wurde nicht gefunden."));
        mvc.perform(delete("/reports/" + first)).andExpect(status().isNotFound());
    }

    @Test
    void calculatesMetricsFromStoredOrdersAndAmendments() throws Exception {
        UUID qrOne = transaction.execute(_ -> OrderTestData.saveOrder(entityManager, OrderSource.QR, "Tisch 1",
                TABLE_ONE, at("2026-12-10T11:59:50Z"), at("2026-12-10T12:00:00Z"),
                item("Pasta", 2, extra("Käse", 1), extra("Sahne", 1))));
        UUID qrTwo = transaction.execute(_ -> OrderTestData.saveOrder(entityManager, OrderSource.QR, "Tisch 1",
                TABLE_ONE, at("2026-12-11T11:59:54Z"), at("2026-12-11T12:00:00Z"),
                item("Pasta", 1, extra("Käse", 1))));
        UUID service = transaction.execute(_ -> OrderTestData.saveOrder(entityManager, OrderSource.SERVICE,
                "Tisch 2", TABLE_TWO, null, at("2026-12-12T12:00:00Z"),
                item("Pizza", 1, extra("Käse", 1))));
        UUID after = transaction.execute(_ -> OrderTestData.saveOrder(entityManager, OrderSource.QR, "Tisch 1",
                TABLE_ONE, at("2026-12-12T23:59:55Z"), at("2026-12-13T00:00:00Z"), item("Pasta", 1)));
        transaction.executeWithoutResult(_ -> {
            OrderTestData.saveOrder(entityManager, OrderSource.QR, "Tisch 1", TABLE_ONE,
                    at("2026-12-09T22:58:50Z"), at("2026-12-09T22:59:00Z"), item("Pasta", 1));
            OrderTestData.saveAmendment(entityManager, qrOne, AmendmentState.APPLIED, at("2026-12-10T13:00:00Z"));
            OrderTestData.saveAmendment(entityManager, qrTwo, AmendmentState.PENDING, at("2026-12-11T14:00:00Z"));
            OrderTestData.saveAmendment(entityManager, qrTwo, AmendmentState.CANCELLED, at("2026-12-11T16:00:00Z"));
            OrderTestData.saveAmendment(entityManager, service, AmendmentState.REJECTED, at("2026-12-12T15:00:00Z"));
            OrderTestData.saveAmendment(entityManager, after, AmendmentState.CANCELLED, at("2026-12-13T10:00:00Z"));
        });

        String all = body(create("Dezember", "2026-12-10", "2026-12-12", "[]").andExpect(status().isCreated()));
        String allId = JsonPath.read(all, "$.id");
        mvc.perform(get("/reports/" + allId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.metrics.orderCount").value(3))
                .andExpect(jsonPath("$.metrics.qrOrders").value(2))
                .andExpect(jsonPath("$.metrics.serviceOrders").value(1))
                .andExpect(jsonPath("$.metrics.qrShare").value(closeTo(2.0 / 3.0, 0.0001)))
                .andExpect(jsonPath("$.metrics.timedOrderCount").value(2))
                .andExpect(jsonPath("$.metrics.averageDraftToSubmissionSeconds").value(closeTo(8.0, 0.0001)))
                .andExpect(jsonPath("$.metrics.commonExtras.length()").value(2))
                .andExpect(jsonPath("$.metrics.commonExtras[0].name").value("Käse"))
                .andExpect(jsonPath("$.metrics.commonExtras[0].quantity").value(4))
                .andExpect(jsonPath("$.metrics.commonExtras[0].orders").value(3))
                .andExpect(jsonPath("$.metrics.commonExtras[1].name").value("Sahne"))
                .andExpect(jsonPath("$.metrics.commonExtras[1].quantity").value(2))
                .andExpect(jsonPath("$.metrics.commonExtras[1].orders").value(1))
                .andExpect(jsonPath("$.metrics.amendmentCount").value(4))
                .andExpect(jsonPath("$.metrics.amendmentsByStatus[0].status").value("PENDING"))
                .andExpect(jsonPath("$.metrics.amendmentsByStatus[0].count").value(1))
                .andExpect(jsonPath("$.metrics.amendmentsByStatus[1].status").value("APPLIED"))
                .andExpect(jsonPath("$.metrics.amendmentsByStatus[2].status").value("REJECTED"))
                .andExpect(jsonPath("$.metrics.amendmentsByStatus[3].status").value("CANCELLED"));

        String tableId = JsonPath.read(body(create("Nur Tisch 2", "2026-12-10", "2026-12-12",
                "[{\"field\":\"TABLE\",\"value\":\"tisch 2\"}]").andExpect(status().isCreated())), "$.id");
        mvc.perform(get("/reports/" + tableId))
                .andExpect(jsonPath("$.metrics.orderCount").value(1))
                .andExpect(jsonPath("$.metrics.qrOrders").value(0))
                .andExpect(jsonPath("$.metrics.qrShare").value(0.0))
                .andExpect(jsonPath("$.metrics.timedOrderCount").value(0))
                .andExpect(jsonPath("$.metrics.averageDraftToSubmissionSeconds").value(nullValue()))
                .andExpect(jsonPath("$.metrics.commonExtras.length()").value(1))
                .andExpect(jsonPath("$.metrics.commonExtras[0].quantity").value(1))
                .andExpect(jsonPath("$.metrics.amendmentCount").value(1))
                .andExpect(jsonPath("$.metrics.amendmentsByStatus[0].status").value("REJECTED"));

        String qrId = JsonPath.read(body(create("Nur QR", "2026-12-10", "2026-12-12",
                "[{\"field\":\"SOURCE\",\"value\":\"QR\"}]").andExpect(status().isCreated())), "$.id");
        mvc.perform(get("/reports/" + qrId))
                .andExpect(jsonPath("$.metrics.orderCount").value(2))
                .andExpect(jsonPath("$.metrics.serviceOrders").value(0))
                .andExpect(jsonPath("$.metrics.qrShare").value(1.0))
                .andExpect(jsonPath("$.metrics.commonExtras[0].quantity").value(3))
                .andExpect(jsonPath("$.metrics.commonExtras[0].orders").value(2))
                .andExpect(jsonPath("$.metrics.amendmentCount").value(3))
                .andExpect(jsonPath("$.metrics.amendmentsByStatus.length()").value(3));

        String emptyId = JsonPath.read(body(create("Leerer Filter", "2026-12-10", "2026-12-12",
                "[{\"field\":\"TABLE\",\"value\":\"Tisch 1\"},{\"field\":\"SOURCE\",\"value\":\"SERVICE\"}]")
                .andExpect(status().isCreated())), "$.id");
        String empty = body(mvc.perform(get("/reports/" + emptyId)).andExpect(status().isOk()));
        assertThat(JsonPath.<Integer>read(empty, "$.metrics.orderCount")).isZero();
        assertThat(JsonPath.<Object>read(empty, "$.metrics.qrShare")).isNull();
        assertThat(JsonPath.<Object>read(empty, "$.metrics.averageDraftToSubmissionSeconds")).isNull();
        assertThat(JsonPath.<List<Object>>read(empty, "$.metrics.commonExtras")).isEmpty();
        assertThat(JsonPath.<Integer>read(empty, "$.metrics.amendmentCount")).isZero();
    }

    @Test
    void showsOnlyTheFiveMostCommonExtras() throws Exception {
        transaction.executeWithoutResult(_ -> OrderTestData.saveOrder(entityManager, OrderSource.QR, "Tisch 1",
                TABLE_ONE, at("2026-12-20T11:59:59Z"), at("2026-12-20T12:00:00Z"),
                item("Pasta", 1, extra("A", 6), extra("B", 5), extra("B2", 5), extra("C", 4), extra("D", 3),
                        extra("E", 2), extra("F", 1))));

        String id = JsonPath.read(body(create("Extras", "2026-12-20", "2026-12-20", "[]")
                .andExpect(status().isCreated())), "$.id");
        String detail = body(mvc.perform(get("/reports/" + id))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.metrics.commonExtras.length()").value(5))
                .andExpect(jsonPath("$.metrics.commonExtras[0].quantity").value(6)));
        assertThat(JsonPath.<List<String>>read(detail, "$.metrics.commonExtras[*].name"))
                .containsExactly("A", "B", "B2", "C", "D");
    }

    @Test
    void includesOrdersPlacedThroughTheRealOrderFlow() throws Exception {
        var pasta = products.findAll().stream().filter(product -> product.getName().equals("Pasta"))
                .findFirst().orElseThrow();
        var water = products.findAll().stream().filter(product -> product.getName().equals("Mineralwasser"))
                .findFirst().orElseThrow();

        mvc.perform(post("/order-drafts/current/items").header("Authorization", "Bearer demo-table-1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(itemBody(pasta.getId())))
                .andExpect(status().isCreated());
        String cart = body(mvc.perform(get("/order-drafts/current")
                .header("Authorization", "Bearer demo-table-1")).andExpect(status().isOk()));
        String cartVersion = JsonPath.read(cart, "$.version");
        mvc.perform(post("/orders").header("Authorization", "Bearer demo-table-1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(submitBody(cartVersion)))
                .andExpect(status().isCreated());

        ResultActions draft = mvc.perform(post("/service/tables/" + TABLE_TWO + "/draft/items")
                        .with(staff("SERVICE")).contentType(MediaType.APPLICATION_JSON)
                        .content(itemBody(water.getId())))
                .andExpect(status().isCreated());
        String serviceVersion = JsonPath.read(body(draft), "$.draft.version");
        mvc.perform(post("/service/tables/" + TABLE_TWO + "/orders").with(staff("SERVICE"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"submissionKey\":\"%s\",\"cartVersion\":\"%s\",\"receiptEmail\":null}"
                                .formatted(UUID.randomUUID(), serviceVersion)))
                .andExpect(status().isCreated());

        String today = LocalDate.now(BERLIN).toString();
        String id = JsonPath.read(body(create("Heute", today, today, "[]").andExpect(status().isCreated())),
                "$.id");
        String detail = body(mvc.perform(get("/reports/" + id)).andExpect(status().isOk()));
        assertThat(JsonPath.<Integer>read(detail, "$.metrics.orderCount")).isEqualTo(2);
        assertThat(JsonPath.<Integer>read(detail, "$.metrics.qrOrders")).isEqualTo(1);
        assertThat(JsonPath.<Integer>read(detail, "$.metrics.serviceOrders")).isEqualTo(1);
        assertThat(JsonPath.<Double>read(detail, "$.metrics.qrShare")).isEqualTo(0.5);
        assertThat(JsonPath.<Integer>read(detail, "$.metrics.timedOrderCount")).isEqualTo(2);
        assertThat(JsonPath.<Object>read(detail, "$.metrics.averageDraftToSubmissionSeconds")).isNotNull();
    }

    @Test
    void rejectsInvalidReportInput() throws Exception {
        expectBadRequest(create("Zu kurz", "2020-02-02", "2020-02-01", "[]"),
                "Das Startdatum darf nicht nach dem Enddatum liegen.");
        expectBadRequest(create("Doppelt", "2020-02-01", "2020-02-02",
                "[{\"field\":\"TABLE\",\"value\":\"Tisch 1\"},{\"field\":\"TABLE\",\"value\":\"Tisch 2\"}]"),
                "Jeder Filter darf nur einmal vorkommen.");
        expectBadRequest(create("Falsche Quelle", "2020-02-01", "2020-02-02",
                "[{\"field\":\"SOURCE\",\"value\":\"KUECHE\"}]"), "Als Quelle ist nur QR oder SERVICE erlaubt.");
        expectBadRequest(create("", "2020-02-01", "2020-02-02", "[]"), "Bitte prüfe deine Eingaben.");
        expectBadRequest(create("Ohne Ende", "2020-02-01", null, "[]"), "Bitte prüfe deine Eingaben.");
        expectBadRequest(create("Falsches Datum", "01.02.2020", "2020-02-02", "[]"),
                "Bitte prüfe deine Eingaben.");
        expectBadRequest(create("x".repeat(121), "2020-02-01", "2020-02-02", "[]"),
                "Bitte prüfe deine Eingaben.");

        mvc.perform(get("/reports?sort=ownerName,asc"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail")
                        .value("Auswertungen lassen sich nach name, createdAt oder fromDate sortieren."));
        mvc.perform(get("/reports?size=51"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value("Pro Seite sind höchstens 50 Auswertungen erlaubt."));
        mvc.perform(get("/reports/not-a-uuid"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value("Bitte prüfe deine Eingaben."));
        mvc.perform(get("/reports/" + UUID.randomUUID())).andExpect(status().isNotFound());
        mvc.perform(put("/reports/" + UUID.randomUUID()).contentType(MediaType.APPLICATION_JSON).content("""
                {"version":0,"name":"Fehlt","fromDate":"2020-01-01","untilDate":"2020-01-02","filters":[]}"""))
                .andExpect(status().isNotFound());
        mvc.perform(delete("/reports/" + UUID.randomUUID())).andExpect(status().isNotFound());
    }

    @Test
    void onlyManagersMayUseReports() throws Exception {
        mvc.perform(get("/reports").with(anonymous()))
                .andExpect(status().isUnauthorized())
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, containsString("no-store")));
        mvc.perform(get("/reports").with(staff("SERVICE"))).andExpect(status().isForbidden());
        mvc.perform(get("/reports").with(staff("KITCHEN"))).andExpect(status().isForbidden());
        mvc.perform(post("/reports").with(staff("SERVICE")).contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"name":"Ohne Recht","fromDate":"2020-01-01","untilDate":"2020-01-02","filters":[]}"""))
                .andExpect(status().isForbidden());
        mvc.perform(get("/reports/" + UUID.randomUUID()).with(anonymous()))
                .andExpect(status().isUnauthorized());
    }

    private ResultActions create(String name, String fromDate, String untilDate, String filters) throws Exception {
        return mvc.perform(post("/reports").with(staff("MANAGER")).contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"name":"%s","fromDate":%s,"untilDate":%s,"filters":%s}"""
                        .formatted(name, jsonDate(fromDate), jsonDate(untilDate), filters)));
    }

    private static List<String> names(ResultActions result) throws Exception {
        return JsonPath.read(body(result), "$.content[*].name");
    }

    private void expectBadRequest(ResultActions result, String detail) throws Exception {
        result.andExpect(status().isBadRequest())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.detail").value(detail));
    }

    private static String jsonDate(String date) {
        return date == null ? "null" : "\"" + date + "\"";
    }

    private static String itemBody(UUID productId) {
        return "{\"productId\":\"%s\",\"quantity\":1,\"note\":\"\",\"extras\":[]}".formatted(productId);
    }

    private static String submitBody(String cartVersion) {
        return "{\"submissionKey\":\"%s\",\"cartVersion\":\"%s\"}".formatted(UUID.randomUUID(), cartVersion);
    }

    // Stored orders and amendments get a fixed instant, so the report dates are predictable.
    private static Instant at(String isoInstant) {
        return Instant.parse(isoInstant);
    }

    private RequestPostProcessor staff(String role) {
        return user(new StaffUserDetails(accounts.findByEmail(role.toLowerCase() + "@gig.local").orElseThrow()));
    }

    private static String body(ResultActions result) throws Exception {
        return result.andReturn().getResponse().getContentAsString();
    }
}
