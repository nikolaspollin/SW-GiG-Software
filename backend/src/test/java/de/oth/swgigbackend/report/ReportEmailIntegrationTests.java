package de.oth.swgigbackend.report;

import com.jayway.jsonpath.JsonPath;
import com.sun.net.httpserver.HttpServer;
import de.oth.swgigbackend.order.OrderSource;
import de.oth.swgigbackend.order.OrderTestData;
import de.oth.swgigbackend.order.OrderTestData.AmendmentState;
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
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.transaction.support.TransactionTemplate;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;

import static de.oth.swgigbackend.order.OrderTestData.extra;
import static de.oth.swgigbackend.order.OrderTestData.item;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.anonymous;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** US34 (F17): managers send a saved report with its KPIs by email. */
@SpringBootTest(properties = {"spring.datasource.url=jdbc:h2:mem:report-email-tests;DB_CLOSE_DELAY=-1",
        "gig.email.token=test-token", "gig.email.sender=gig@example.com"})
@AutoConfigureMockMvc
@ActiveProfiles({"cart-demo", "demo-data", "demo-accounts"})
@WithManagerSession
class ReportEmailIntegrationTests {
    private static final UUID TABLE_ONE = new UUID(0, 1);
    private static final UUID TABLE_TWO = new UUID(0, 2);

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
    @Autowired private EntityManager entityManager;
    @Autowired private TransactionTemplate transaction;
    @Autowired private SavedReportRepository reports;
    @Autowired private StaffRepository accounts;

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
    void setUp() {
        reports.deleteAll();
        transaction.executeWithoutResult(_ -> OrderTestData.deleteAllOrders(entityManager));
        mails.clear();
        mailAuthorizations.clear();
        mailStatus = 200;
    }

    @Test
    void sendsTheReportContentToTheRecipientAndKeepsTheReport() throws Exception {
        UUID qrOne = transaction.execute(_ -> OrderTestData.saveOrder(entityManager, OrderSource.QR, "Tisch 1",
                TABLE_ONE, at("2026-12-10T11:59:50Z"), at("2026-12-10T12:00:00Z"),
                item("Pasta", 2, extra("Käse", 1), extra("Sahne", 1))));
        UUID qrTwo = transaction.execute(_ -> OrderTestData.saveOrder(entityManager, OrderSource.QR, "Tisch 1",
                TABLE_ONE, at("2026-12-10T11:59:54Z"), at("2026-12-10T12:00:00Z"),
                item("Pasta", 1, extra("Käse", 1))));
        transaction.executeWithoutResult(_ -> {
            OrderTestData.saveOrder(entityManager, OrderSource.SERVICE, "Tisch 2", TABLE_TWO, null,
                    at("2026-12-10T12:30:00Z"), item("Pizza", 1, extra("Käse", 1)));
            OrderTestData.saveAmendment(entityManager, qrOne, AmendmentState.APPLIED, at("2026-12-10T13:00:00Z"));
            OrderTestData.saveAmendment(entityManager, qrTwo, AmendmentState.PENDING, at("2026-12-11T14:00:00Z"));
            OrderTestData.saveAmendment(entityManager, qrTwo, AmendmentState.CANCELLED, at("2026-12-11T16:00:00Z"));
        });
        String id = createReport(" Abendvergleich ", "2026-12-10", "2026-12-11",
                "[{\"field\":\"TABLE\",\"value\":\"Tisch 1\"}]");
        String before = body(mvc.perform(get("/reports/" + id)).andExpect(status().isOk()));

        send(id, "manager@example.com")
                .andExpect(status().isNoContent())
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, containsString("no-store")));

        assertThat(mails).hasSize(1);
        assertThat(mailAuthorizations).containsExactly("Bearer test-token");
        String mail = mails.getFirst();
        assertThat((String) JsonPath.read(mail, "$.from")).isEqualTo("GIG <gig@example.com>");
        assertThat((String) JsonPath.read(mail, "$.to[0]")).isEqualTo("manager@example.com");
        assertThat((String) JsonPath.read(mail, "$.subject"))
                .isEqualTo("Auswertung – Abendvergleich (10.12.2026 – 11.12.2026)");
        assertThat(JsonPath.<String>read(mail, "$.text").replace('\u00a0', ' ')).contains(
                "Auswertung: Abendvergleich",
                "Zeitraum: 10.12.2026 – 11.12.2026",
                "Filter: Tisch: Tisch 1",
                "Erstellt von: Demo Manager",
                "Bestellungen: 2 (2 per QR-Code, 0 durch den Service)",
                "QR-Anteil: 100 % (2 von 2 Bestellungen)",
                "Zeit bis zur Bestellung: 8,0 s (Durchschnitt aus 2 Bestellungen)",
                "Häufige Extras:\n  1. Käse – 3× in 2 Bestellungen\n  2. Sahne – 2× in 1 Bestellung",
                "Korrekturen: 3 (Offen: 1, Angewendet: 1, Storniert: 1)");

        String after = body(mvc.perform(get("/reports/" + id)).andExpect(status().isOk()));
        assertThat(JsonPath.<Integer>read(after, "$.report.version"))
                .isEqualTo(JsonPath.<Integer>read(before, "$.report.version"));
        assertThat((String) JsonPath.read(after, "$.report.updatedAt"))
                .isEqualTo((String) JsonPath.read(before, "$.report.updatedAt"));
    }

    @Test
    void doesNotSendAnUnseenChangeToTheDateRange() throws Exception {
        String id = createReport("Januar", "2020-01-01", "2020-01-31", "[]");
        mvc.perform(put("/reports/" + id).with(staff("MANAGER")).contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"version":0,"name":"Jahr","fromDate":"2020-01-01","untilDate":"2020-12-31","filters":[]}"""))
                .andExpect(status().isOk());

        send(id, "manager@example.com").andExpect(status().isConflict());
        assertThat(mails).isEmpty();
    }

    @Test
    void sendsNoDataForAnEmptyPeriod() throws Exception {
        String id = createReport("Leer\\nZeile", "2020-01-31", "2020-01-31", "[]");

        send(id, "manager@example.com").andExpect(status().isNoContent());

        String mail = mails.getFirst();
        assertThat((String) JsonPath.read(mail, "$.subject")).isEqualTo("Auswertung – Leer Zeile (31.01.2020)");
        assertThat(JsonPath.<String>read(mail, "$.text"))
                .contains("Auswertung: Leer Zeile", "Zeitraum: 31.01.2020", "Filter: Alle Bestellungen",
                        "Keine Daten im gewählten Zeitraum.")
                .doesNotContain("QR-Anteil", "Bestellungen: 0", "0 %", "0,0 s");
    }

    @Test
    void failedSendKeepsTheReportAndCanBeRetried() throws Exception {
        String id = createReport("Retry", "2020-01-01", "2020-01-31", "[]");
        String before = body(mvc.perform(get("/reports/" + id)).andExpect(status().isOk()));
        mailStatus = 503;

        send(id, "manager@example.com")
                .andExpect(status().isBadGateway())
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, containsString("no-store")))
                .andExpect(jsonPath("$.detail")
                        .value("Die E-Mail konnte nicht gesendet werden. Bitte erneut versuchen."));
        assertThat(mails).hasSize(1);
        String afterFailure = body(mvc.perform(get("/reports/" + id)).andExpect(status().isOk()));
        assertThat(JsonPath.<Integer>read(afterFailure, "$.report.version"))
                .isEqualTo(JsonPath.<Integer>read(before, "$.report.version"));

        mailStatus = 200;
        send(id, "manager@example.com").andExpect(status().isNoContent());
        assertThat(mails).hasSize(2);
        assertThat((String) JsonPath.read(mails.get(1), "$.to[0]")).isEqualTo("manager@example.com");
    }

    @Test
    void rejectsInvalidRecipientsAndUnknownReports() throws Exception {
        String id = createReport("Prüfung", "2020-01-01", "2020-01-31", "[]");
        for (String invalid : List.of("", "   ", "manager", "manager@", "a".repeat(250) + "@example.com")) {
            send(id, invalid).andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.detail").value("Bitte prüfe deine Eingaben."));
        }
        mvc.perform(post("/reports/" + id + "/send").with(staff("MANAGER"))
                        .contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isBadRequest());
        mvc.perform(post("/reports/not-a-uuid/send").with(staff("MANAGER"))
                        .contentType(MediaType.APPLICATION_JSON).content(recipientBody()))
                .andExpect(status().isBadRequest());
        mvc.perform(post("/reports/" + UUID.randomUUID() + "/send").with(staff("MANAGER"))
                        .contentType(MediaType.APPLICATION_JSON).content(recipientBody()))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.detail").value("Die Auswertung wurde nicht gefunden."));
        assertThat(mails).isEmpty();
    }

    @Test
    void onlyManagersMaySendReports() throws Exception {
        String id = createReport("Rechte", "2020-01-01", "2020-01-31", "[]");
        mvc.perform(post("/reports/" + id + "/send").with(anonymous())
                        .contentType(MediaType.APPLICATION_JSON).content(recipientBody()))
                .andExpect(status().isUnauthorized())
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, containsString("no-store")));
        for (String role : List.of("SERVICE", "KITCHEN", "BAR")) {
            mvc.perform(post("/reports/" + id + "/send").with(staff(role))
                            .contentType(MediaType.APPLICATION_JSON).content(recipientBody()))
                    .andExpect(status().isForbidden());
        }
        assertThat(mails).isEmpty();
    }

    private String createReport(String name, String fromDate, String untilDate, String filters) throws Exception {
        return JsonPath.read(body(mvc.perform(post("/reports").with(staff("MANAGER"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"name":"%s","fromDate":"%s","untilDate":"%s","filters":%s}"""
                                .formatted(name, fromDate, untilDate, filters)))
                .andExpect(status().isCreated())), "$.id");
    }

    private ResultActions send(String id, String recipient) throws Exception {
        return mvc.perform(post("/reports/" + id + "/send").with(staff("MANAGER"))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"recipient\":\"%s\",\"version\":0}".formatted(recipient)));
    }

    private static String recipientBody() {
        return "{\"recipient\":\"manager@example.com\",\"version\":0}";
    }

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
