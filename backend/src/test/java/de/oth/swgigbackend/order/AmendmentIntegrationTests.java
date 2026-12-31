package de.oth.swgigbackend.order;

import com.jayway.jsonpath.JsonPath;
import de.oth.swgigbackend.category.domain.Category;
import de.oth.swgigbackend.category.persistence.CategoryRepository;
import de.oth.swgigbackend.preparation.application.PreparationBatchService;
import de.oth.swgigbackend.preparation.application.PreparationTicketService;
import de.oth.swgigbackend.preparation.application.ProductionNotificationService.AmendmentDecided;
import de.oth.swgigbackend.preparation.domain.PreparationItem;
import de.oth.swgigbackend.preparation.domain.PreparationStation;
import de.oth.swgigbackend.preparation.domain.PreparationStation.Type;
import de.oth.swgigbackend.preparation.domain.PreparationTicket;
import de.oth.swgigbackend.preparation.domain.PreparationTicket.Status;
import de.oth.swgigbackend.preparation.domain.RoutingRule;
import de.oth.swgigbackend.preparation.persistence.PreparationStationRepository;
import de.oth.swgigbackend.preparation.persistence.PreparationTicketRepository;
import de.oth.swgigbackend.preparation.persistence.RoutingRuleRepository;
import de.oth.swgigbackend.preparation.persistence.ShortageRepository;
import de.oth.swgigbackend.product.domain.Product;
import de.oth.swgigbackend.product.persistence.ProductRepository;
import de.oth.swgigbackend.security.StaffUserDetails;
import de.oth.swgigbackend.security.WithManagerSession;
import de.oth.swgigbackend.staff.persistence.StaffRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.event.ApplicationEvents;
import org.springframework.test.context.event.RecordApplicationEvents;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.EnumSet;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;

import static de.oth.swgigbackend.menu.domain.LifecycleStatus.ACTIVE;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.containsInAnyOrder;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.anonymous;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** US21 and US22 (F11): service staff correct submitted orders, stations decide on started items. */
@SpringBootTest(properties = "spring.datasource.url=jdbc:h2:mem:amendment-tests;DB_CLOSE_DELAY=-1")
@AutoConfigureMockMvc
@ActiveProfiles({"cart-demo", "demo-accounts"})
@WithManagerSession
@RecordApplicationEvents
class AmendmentIntegrationTests {
    private static final String TABLE = "/service/tables/00000000-0000-0000-0000-000000000001";
    private static final String OTHER_TABLE = "/service/tables/00000000-0000-0000-0000-000000000002";

    @Autowired private MockMvc mvc;
    @Autowired private TransactionTemplate transaction;
    @Autowired private OrderRepository orders;
    @Autowired private AmendmentRepository amendments;
    @Autowired private PreparationTicketService ticketService;
    @Autowired private PreparationBatchService batches;
    @Autowired private PreparationTicketRepository tickets;
    @Autowired private ShortageRepository shortages;
    @Autowired private RoutingRuleRepository rules;
    @Autowired private PreparationStationRepository stations;
    @Autowired private ProductRepository products;
    @Autowired private CategoryRepository categories;
    @Autowired private StaffRepository accounts;
    @Autowired private ApplicationEvents events;

    private Product pasta;
    private Product pizza;
    private Product soup;
    private Product water;
    private PreparationStation kitchen;
    private PreparationStation bar;

    @BeforeEach
    void setUp() {
        amendments.deleteAll();
        orders.deleteAll();
        tickets.deleteAll();
        shortages.deleteAll();
        rules.deleteAllInBatch();
        stations.deleteAll();
        products.deleteAllInBatch();
        categories.deleteAllInBatch();

        var mains = categories.save(new Category("Hauptgerichte", "mains", ACTIVE));
        var drinks = categories.save(new Category("Getränke", "drinks", ACTIVE));
        pasta = products.save(new Product("Pasta", null, new BigDecimal("12.50"), ACTIVE, true, mains));
        pizza = products.save(new Product("Pizza", null, new BigDecimal("11.00"), ACTIVE, true, mains));
        soup = products.save(new Product("Suppe", null, new BigDecimal("6.00"), ACTIVE, true, mains));
        water = products.save(new Product("Mineralwasser", null, new BigDecimal("3.20"), ACTIVE, true, drinks));
        kitchen = station("Küche", Type.KITCHEN, 4, "kitchen@gig.local");
        bar = station("Schänke", Type.BAR, 2, "bar@gig.local");
        rules.save(new RoutingRule(kitchen, RoutingRule.TargetType.CATEGORY, mains.getId(), true));
        rules.save(new RoutingRule(bar, RoutingRule.TargetType.CATEGORY, drinks.getId(), true));
    }

    @Test
    void changesUnstartedItemsAtOnceAndKeepsTheOriginalOrder() throws Exception {
        String order = order(TABLE, pasta, pizza, soup, water);

        // Removing the first of several items moves the others up in the ticket.
        String amendment = id(amend(order, "Gast hat sich umentschieden", change(order, "Pasta", 0, null),
                change(order, "Suppe", 3, " Ohne Sahne "))
                .andExpect(status().isCreated())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.status").value("APPLIED"))
                .andExpect(jsonPath("$.orderId").value(order))
                .andExpect(jsonPath("$.tableName").value("Tisch 1"))
                .andExpect(jsonPath("$.reason").value("Gast hat sich umentschieden"))
                .andExpect(jsonPath("$.author").value("Demo Manager"))
                .andExpect(jsonPath("$.changes[0].itemId").value(itemId(order, "Pasta")))
                .andExpect(jsonPath("$.changes[0].previousQuantity").value(1))
                .andExpect(jsonPath("$.changes[0].quantity").value(0))
                .andExpect(jsonPath("$.changes[1].note").value("Ohne Sahne"))
                .andExpect(jsonPath("$.history.length()").value(2))
                .andExpect(jsonPath("$.history[1].action").value("APPLIED")));

        assertThat(ticketItems(kitchen, order))
                .extracting(PreparationItem::productName, PreparationItem::quantity, PreparationItem::note)
                .containsExactlyInAnyOrder(tuple("Pizza", 1, null), tuple("Suppe", 3, "Ohne Sahne"));
        assertThat(ticketItems(bar, order)).singleElement().extracting(PreparationItem::quantity).isEqualTo(1);

        mvc.perform(get(TABLE + "/orders"))
                .andExpect(jsonPath("$[0].order.items[*].name", containsInAnyOrder("Pizza", "Suppe", "Mineralwasser")))
                .andExpect(jsonPath("$[0].order.total").value(32.20))
                .andExpect(jsonPath("$[0].amendments[0].id").value(amendment));
        transaction.executeWithoutResult(_ -> {
            var original = orders.findById(UUID.fromString(order)).orElseThrow();
            assertThat(original.items).extracting(item -> item.quantity).containsExactly(1, 1, 1, 1);
            assertThat(original.total).isEqualByComparingTo("32.70");
        });
    }

    @Test
    void guestsSeeTheCorrectedOrderButNotTheReason() throws Exception {
        String order = order(TABLE, pasta, water);
        amend(order, "Internal remark", change(order, "Pasta", 2, null)).andExpect(status().isCreated());

        for (String url : List.of("/orders", "/orders/" + order)) {
            mvc.perform(get(url).header("Authorization", "Bearer demo-table-1"))
                    .andExpect(status().isOk())
                    .andExpect(content().string(containsString("28.2")))
                    .andExpect(content().string(not(containsString("Internal remark"))));
        }
    }

    @Test
    void laterAmendmentsBuildOnAppliedOnesAndKeepThePriceFromTheOrder() throws Exception {
        String order = order(TABLE, pasta);
        amend(order, "Eine mehr", change(order, "Pasta", 2, null)).andExpect(jsonPath("$.status").value("APPLIED"));
        updateProduct(pasta, "14.00", true);

        amend(order, "Noch eine", change(order, "Pasta", 3, null))
                .andExpect(jsonPath("$.status").value("APPLIED"))
                .andExpect(jsonPath("$.changes[0].previousQuantity").value(2));

        mvc.perform(get(TABLE + "/orders")).andExpect(jsonPath("$[0].order.total").value(37.50));
        assertThat(ticketItems(kitchen, order)).singleElement().extracting(PreparationItem::quantity).isEqualTo(3);
    }

    @Test
    void removingEverythingCancelsTheTicketOfTheStation() throws Exception {
        String order = order(TABLE, pasta, water);
        amend(order, "Nur Getränke", change(order, "Pasta", 0, null)).andExpect(status().isCreated());

        assertThat(ticket(kitchen, order).getStatus()).isEqualTo(Status.CANCELLED);
        assertThat(ticket(kitchen, order).getCancellationReason()).isEqualTo("Nur Getränke");
        assertThat(ticket(bar, order).getStatus()).isEqualTo(Status.QUEUED);
        mvc.perform(get(TABLE + "/orders")).andExpect(jsonPath("$[0].order.total").value(3.20));
        amend(order, "Doch Pasta", "{\"itemId\":\"%s\",\"quantity\":1}".formatted(ticketItems(kitchen, order).getFirst().orderItemId()))
                .andExpect(status().isUnprocessableEntity());
    }

    @Test
    void startedItemsWaitForApprovalAndNothingIsAppliedPartly() throws Exception {
        String order = order(TABLE, pasta, water);
        advance(kitchen, order, Status.IN_PROGRESS);

        amend(order, "Allergie", change(order, "Pasta", 1, "Ohne Käse"), change(order, "Mineralwasser", 2, null))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("PENDING"))
                .andExpect(jsonPath("$.history.length()").value(1));

        assertThat(ticketItems(kitchen, order)).singleElement().extracting(PreparationItem::note).isNull();
        assertThat(ticketItems(bar, order)).singleElement().extracting(PreparationItem::quantity).isEqualTo(1);
        mvc.perform(get(TABLE + "/orders"))
                .andExpect(jsonPath("$[0].order.total").value(15.70));
        amend(order, "Noch eine Änderung", change(order, "Pasta", 2, null)).andExpect(status().isConflict());
    }

    @Test
    void pendingAmendmentsCanBeEditedOnlyFromTheirCurrentVersion() throws Exception {
        String order = order(TABLE, pasta, water);
        advance(kitchen, order, Status.IN_PROGRESS);
        String created = body(amend(order, "Allergie", change(order, "Pasta", 1, "Ohne Käse")));
        String id = JsonPath.read(created, "$.id");
        int version = JsonPath.read(created, "$.version");

        String edited = body(edit(id, version, "Unverträglichkeit", change(order, "Pasta", 2, "Ohne Käse"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("PENDING"))
                .andExpect(jsonPath("$.reason").value("Unverträglichkeit"))
                .andExpect(jsonPath("$.changes.length()").value(1))
                .andExpect(jsonPath("$.changes[0].quantity").value(2))
                .andExpect(jsonPath("$.history[0].reason").value("Allergie"))
                .andExpect(jsonPath("$.history[0].details").value("Pasta: 1 ×, Notiz: Ohne Käse"))
                .andExpect(jsonPath("$.history[1].action").value("EDITED")));
        edit(id, version, "Veraltet", change(order, "Pasta", 3, null)).andExpect(status().isConflict());

        // Without the started item nobody has to approve it anymore.
        int newVersion = JsonPath.read(edited, "$.version");
        edit(id, newVersion, "Nur Wasser", change(order, "Mineralwasser", 2, null))
                .andExpect(jsonPath("$.status").value("APPLIED"));
        assertThat(ticketItems(bar, order)).singleElement().extracting(PreparationItem::quantity).isEqualTo(2);
        edit(id, newVersion + 1, "Zu spät", change(order, "Mineralwasser", 3, null)).andExpect(status().isConflict());
        mvc.perform(delete("/service/amendments/" + id).with(staff("MANAGER"))).andExpect(status().isConflict());
    }

    @Test
    void cancelledAmendmentsAreKeptAndFreeTheItem() throws Exception {
        String order = order(TABLE, pasta);
        advance(kitchen, order, Status.IN_PROGRESS);
        String id = id(amend(order, "Allergie", change(order, "Pasta", 0, null)));

        mvc.perform(delete("/service/amendments/" + id).with(staff("MANAGER")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("CANCELLED"))
                .andExpect(jsonPath("$.history[1].action").value("CANCELLED"));

        assertThat(ticketItems(kitchen, order)).hasSize(1);
        amend(order, "Neuer Versuch", change(order, "Pasta", 2, null)).andExpect(status().isCreated());
        mvc.perform(get("/service/amendments")).andExpect(jsonPath("$.page.totalElements").value(2));
        mvc.perform(delete("/service/amendments/" + UUID.randomUUID()).with(staff("MANAGER"))).andExpect(status().isNotFound());
    }

    @Test
    void invalidAmendmentsChangeNothing() throws Exception {
        String order = order(TABLE, pasta, water);
        String other = order(OTHER_TABLE, pasta);
        String pastaTwice = change(order, "Pasta", 2, null);

        amend(order, " ", pastaTwice).andExpect(status().isBadRequest());
        amend(order, "x".repeat(501), pastaTwice).andExpect(status().isBadRequest());
        amend(order, "Ohne Änderung").andExpect(status().isBadRequest());
        amend(order, "Zu viele", change(order, "Pasta", 100, null)).andExpect(status().isBadRequest());
        // A missing quantity must not remove the item.
        amend(order, "Ohne Menge", "{\"itemId\":\"%s\"}".formatted(itemId(order, "Pasta")))
                .andExpect(status().isBadRequest());

        amend(order, "Gleich", change(order, "Pasta", 1, "")).andExpect(status().isUnprocessableEntity());
        amend(order, "Doppelt", pastaTwice, pastaTwice).andExpect(status().isUnprocessableEntity());
        amend(order, "Fremd", change(other, "Pasta", 2, null)).andExpect(status().isUnprocessableEntity());
        amend(UUID.randomUUID().toString(), "Unbekannt", pastaTwice).andExpect(status().isNotFound());

        advance(bar, order, Status.IN_PROGRESS);
        advance(bar, order, Status.READY);
        advance(bar, order, Status.DELIVERED);
        // One item that can't be changed stops the whole amendment.
        amend(order, "Schon da", pastaTwice, change(order, "Mineralwasser", 0, null))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.detail").value(containsString("ausgeliefert")));

        assertThat(amendments.count()).isZero();
        assertThat(ticketItems(kitchen, order)).singleElement().extracting(PreparationItem::quantity).isEqualTo(1);
    }

    @Test
    void moreServingsNeedAnAvailableProductAndAnOpenStation() throws Exception {
        String order = order(TABLE, pasta, pasta, water);
        amend(order, "Zwei", change(order, "Mineralwasser", 3, null)).andExpect(status().isCreated());
        updateProduct(water, "3.20", false);
        pause(kitchen);

        amend(order, "Mehr", change(order, "Mineralwasser", 4, null))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.detail").value(containsString("nicht verfügbar")));
        amend(order, "Mehr", change(order, "Pasta", 2, null))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.detail").value(containsString("keine Bestellungen")));
        amend(order, "Weniger", change(order, "Mineralwasser", 1, null), change(order, "Pasta", 0, null))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("APPLIED"));
    }

    @Test
    void aStationThatStartsAtTheSameTimeNeverGetsAnUnapprovedChange() throws Exception {
        for (int round = 0; round < 10; round++) {
            String order = order(TABLE, pasta);
            String change = change(order, "Pasta", 2, null);
            UUID ticket = ticket(kitchen, order).getId();

            var start = CompletableFuture.runAsync(() ->
                    ticketService.changeStatus(ticket, EnumSet.of(Type.KITCHEN), Status.IN_PROGRESS));
            // On this thread, because only this one is signed in.
            String result = JsonPath.read(body(amend(order, "Gleichzeitig", change).andExpect(status().isCreated())),
                    "$.status");
            start.get(10, TimeUnit.SECONDS);

            // Either the change came first and is in the ticket, or it waits for the kitchen.
            assertThat(ticketItems(kitchen, order)).singleElement().extracting(PreparationItem::quantity)
                    .isEqualTo(result.equals("APPLIED") ? 2 : 1);
        }
    }

    @Test
    void everyStartedStationHasToApproveBeforeAnythingChanges() throws Exception {
        String order = order(TABLE, pasta, water);
        advance(kitchen, order, Status.IN_PROGRESS);
        advance(bar, order, Status.IN_PROGRESS);
        String id = id(amend(order, "Allergie", change(order, "Pasta", 1, "Ohne Käse"),
                change(order, "Mineralwasser", 2, null)));

        awaiting(kitchen, "KITCHEN")
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].id").value(id))
                .andExpect(jsonPath("$[0].ticketId").value(ticket(kitchen, order).getId().toString()))
                .andExpect(jsonPath("$[0].reason").value("Allergie"))
                .andExpect(jsonPath("$[0].changes").value("Pasta: 1 ×, Notiz: Ohne Käse"));
        approve(kitchen, "KITCHEN", order, id).andExpect(status().isNoContent());
        approve(kitchen, "KITCHEN", order, id).andExpect(status().isConflict());
        awaiting(kitchen, "KITCHEN").andExpect(jsonPath("$.length()").value(0));
        assertThat(ticketItems(kitchen, order)).singleElement().extracting(PreparationItem::note).isNull();
        mvc.perform(get(TABLE + "/orders")).andExpect(jsonPath("$[0].order.total").value(15.70));

        approve(bar, "BAR", order, id).andExpect(status().isNoContent());
        approve(bar, "BAR", order, id).andExpect(status().isConflict());
        assertThat(ticketItems(kitchen, order)).singleElement().extracting(PreparationItem::note).isEqualTo("Ohne Käse");
        assertThat(ticketItems(bar, order)).singleElement().extracting(PreparationItem::quantity).isEqualTo(2);
        mvc.perform(get(TABLE + "/orders"))
                .andExpect(jsonPath("$[0].order.total").value(18.90))
                .andExpect(jsonPath("$[0].amendments[0].history[*].action",
                        contains("CREATED", "APPROVED", "APPROVED", "APPLIED")))
                .andExpect(jsonPath("$[0].amendments[0].history[1].author").value("Demo Kitchen"));
        assertThat(events.stream(AmendmentDecided.class))
                .extracting(AmendmentDecided::stationName, AmendmentDecided::outcome)
                .containsExactly(tuple("Küche", "Korrektur freigegeben, weitere Station offen"),
                        tuple("Schänke", "Korrektur übernommen"));
    }

    @Test
    void rejectionNeedsAReasonAndKeepsTheOrder() throws Exception {
        String order = order(TABLE, pasta);
        advance(kitchen, order, Status.IN_PROGRESS);
        String id = id(amend(order, "Doch nicht", change(order, "Pasta", 0, null)));

        reject(kitchen, "KITCHEN", order, id, " ").andExpect(status().isBadRequest());
        reject(kitchen, "KITCHEN", order, id, "Schon auf dem Teller").andExpect(status().isNoContent());
        approve(kitchen, "KITCHEN", order, id).andExpect(status().isConflict());

        assertThat(ticketItems(kitchen, order)).hasSize(1);
        mvc.perform(get("/service/amendments?status=REJECTED"))
                .andExpect(jsonPath("$.content[0].reason").value("Doch nicht"))
                .andExpect(jsonPath("$.content[0].history[1].action").value("REJECTED"))
                .andExpect(jsonPath("$.content[0].history[1].reason").value("Schon auf dem Teller"));
        assertThat(events.stream(AmendmentDecided.class)).extracting(AmendmentDecided::outcome)
                .containsExactly("Korrektur abgelehnt");
        amend(order, "Neuer Versuch", change(order, "Pasta", 2, null)).andExpect(status().isCreated());
    }

    @Test
    void onlyTheResponsibleStationDecides() throws Exception {
        String order = order(TABLE, pasta, water);
        advance(kitchen, order, Status.IN_PROGRESS);
        String id = id(amend(order, "Allergie", change(order, "Pasta", 1, "Ohne Käse"),
                change(order, "Mineralwasser", 2, null)));

        for (String role : List.of("SERVICE", "MANAGER")) {
            awaiting(kitchen, role).andExpect(status().isForbidden());
        }
        for (String role : List.of("BAR", "SERVICE", "MANAGER")) {
            approve(kitchen, role, order, id).andExpect(status().isForbidden());
            reject(kitchen, role, order, id, "Nein").andExpect(status().isForbidden());
        }
        mvc.perform(get("/preparation-tickets/amendments?stationId=" + kitchen.getId()).with(anonymous()))
                .andExpect(status().isUnauthorized());
        mvc.perform(get("/service/amendments").with(staff("KITCHEN"))).andExpect(status().isForbidden());
        // The bar has not started, so it has nothing to decide.
        awaiting(bar, "BAR").andExpect(jsonPath("$.length()").value(0));
        reject(bar, "BAR", order, id, "Nein").andExpect(status().isConflict());
        approve(kitchen, "KITCHEN", order(OTHER_TABLE, pasta), id).andExpect(status().isNotFound());
        assertThat(ticketItems(bar, order)).singleElement().extracting(PreparationItem::quantity).isEqualTo(1);
    }

    @Test
    void staffOfAnotherKitchenNeitherSeesNorDecidesTheAmendment() throws Exception {
        String order = order(TABLE, pasta);
        advance(kitchen, order, Status.IN_PROGRESS);
        String id = id(amend(order, "Eine mehr", change(order, "Pasta", 2, null)));
        awaiting(kitchen, "KITCHEN").andExpect(jsonPath("$.length()").value(1));

        // The cook moves to the other kitchen while still signed in.
        assign(kitchen);
        var grill = station("Grill", Type.KITCHEN, 1, "kitchen@gig.local");
        awaiting(kitchen, "KITCHEN").andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(0));
        awaiting(grill, "KITCHEN").andExpect(jsonPath("$.length()").value(0));
        approve(kitchen, "KITCHEN", order, id).andExpect(status().isForbidden());
        reject(kitchen, "KITCHEN", order, id, "Nein").andExpect(status().isForbidden());

        assign(kitchen, "kitchen@gig.local");
        approve(kitchen, "KITCHEN", order, id).andExpect(status().isNoContent());
    }

    @Test
    void anEditedAmendmentNeedsNewApprovals() throws Exception {
        String order = order(TABLE, pasta, water);
        advance(kitchen, order, Status.IN_PROGRESS);
        advance(bar, order, Status.IN_PROGRESS);
        String water = change(order, "Mineralwasser", 2, null);
        String id = id(amend(order, "Mehr", change(order, "Pasta", 2, null), water));
        approve(kitchen, "KITCHEN", order, id).andExpect(status().isNoContent());
        int seen = version(id);

        edit(id, seen, "Noch mehr", change(order, "Pasta", 3, null) + "," + water)
                .andExpect(jsonPath("$.status").value("PENDING"));
        decide(bar, "BAR", order, id, "approval", "{\"version\":%d}".formatted(seen)).andExpect(status().isConflict());
        approve(bar, "BAR", order, id).andExpect(status().isNoContent());
        assertThat(ticketItems(kitchen, order)).singleElement().extracting(PreparationItem::quantity).isEqualTo(1);
        approve(kitchen, "KITCHEN", order, id).andExpect(status().isNoContent());
        assertThat(ticketItems(kitchen, order)).singleElement().extracting(PreparationItem::quantity).isEqualTo(3);
    }

    @Test
    void finishedItemsOnlyChangeWithApprovalAndDeliveredOnesNever() throws Exception {
        String order = order(TABLE, pasta);
        advance(kitchen, order, Status.IN_PROGRESS);
        advance(kitchen, order, Status.READY);

        // More servings are new work for the kitchen.
        String more = id(amend(order, "Eine mehr", change(order, "Pasta", 2, null)));
        approve(kitchen, "KITCHEN", order, more).andExpect(status().isNoContent());
        assertThat(ticket(kitchen, order).getStatus()).isEqualTo(Status.IN_PROGRESS);
        advance(kitchen, order, Status.READY);

        String less = id(amend(order, "Eine weniger", change(order, "Pasta", 1, null)));
        assertThat(ticketItems(kitchen, order)).singleElement().extracting(PreparationItem::quantity).isEqualTo(2);
        approve(kitchen, "KITCHEN", order, less).andExpect(status().isNoContent());
        assertThat(ticket(kitchen, order).getStatus()).isEqualTo(Status.READY);

        String late = id(amend(order, "Zu spät", change(order, "Pasta", 0, null)));
        advance(kitchen, order, Status.DELIVERED);
        approve(kitchen, "KITCHEN", order, late).andExpect(status().isConflict())
                .andExpect(jsonPath("$.detail").value(containsString("ausgeliefert")));
        assertThat(ticketItems(kitchen, order)).singleElement().extracting(PreparationItem::quantity).isEqualTo(1);
        reject(kitchen, "KITCHEN", order, late, "Schon serviert").andExpect(status().isNoContent());
    }

    @Test
    void approvedRemovalOfEverythingCancelsAStartedTicket() throws Exception {
        String order = order(TABLE, pasta);
        advance(kitchen, order, Status.IN_PROGRESS);
        String id = id(amend(order, "Gast geht", change(order, "Pasta", 0, null)));

        approve(kitchen, "KITCHEN", order, id).andExpect(status().isNoContent());
        assertThat(ticket(kitchen, order).getStatus()).isEqualTo(Status.CANCELLED);
        assertThat(ticket(kitchen, order).getCancellationReason()).isEqualTo("Gast geht");
        mvc.perform(get(TABLE + "/orders")).andExpect(jsonPath("$[0].order.total").value(0));
    }

    @Test
    void searchesByTableStatusAndDate() throws Exception {
        String first = order(TABLE, pasta);
        String second = order(OTHER_TABLE, water);
        String applied = id(amend(second, "Zweiter Tisch", change(second, "Mineralwasser", 2, null)));
        advance(kitchen, first, Status.IN_PROGRESS);
        String pending = id(amend(first, "Erster Tisch", change(first, "Pasta", 2, null)));

        assertFound("", pending, applied);
        assertFound("?sort=createdAt,asc", applied, pending);
        assertFound("?tableName=tisch 2", applied);
        assertFound("?status=PENDING", pending);
        assertFound("?status=PENDING,APPLIED&tableName=1", pending);
        assertFound("?status=CANCELLED");
        assertFound("?from=" + Instant.now().minusSeconds(60) + "&until=" + Instant.now().plusSeconds(60),
                pending, applied);
        assertFound("?until=" + Instant.now().minusSeconds(60));
        mvc.perform(get("/service/amendments?size=1&page=1"))
                .andExpect(jsonPath("$.content[0].id").value(applied))
                .andExpect(jsonPath("$.page.totalPages").value(2));

        mvc.perform(get("/service/amendments?sort=reason")).andExpect(status().isBadRequest());
        mvc.perform(get("/service/amendments?status=UNKNOWN")).andExpect(status().isBadRequest());
        mvc.perform(get("/service/amendments?from=2026-12-24T00:00:00Z&until=2026-12-23T00:00:00Z"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void holdsOnlyTheReportedTicketAndCorrectsTheOrderOnce() throws Exception {
        var order = order(TABLE, pasta, pizza, water);
        var path = "/preparation-tickets/" + ticket(kitchen, order).getId();
        var item = itemId(order, "Pasta");
        var id = id(report(path, item).andExpect(status().isCreated())
                .andExpect(jsonPath("$.items[0].productName").value("Pasta")));
        report(path, item).andExpect(status().isConflict());
        mvc.perform(put(path + "/status").with(staff("KITCHEN")).contentType(MediaType.APPLICATION_JSON)
                .content("{\"status\":\"IN_PROGRESS\"}")).andExpect(status().isConflict());
        mvc.perform(delete(path).with(staff("KITCHEN")).contentType(MediaType.APPLICATION_JSON)
                .content("{\"reason\":\"Fehlt\"}")).andExpect(status().isConflict());
        amend(order, "Fehlt", change(order, "Pasta", 0, null)).andExpect(status().isConflict());
        advance(bar, order, Status.IN_PROGRESS);
        mvc.perform(get("/preparation-tickets/shortages?tableName=tisch 1&status=OPEN").with(staff("SERVICE")))
                .andExpect(jsonPath("$.content[0].id").value(id))
                .andExpect(jsonPath("$.content[0].stationName").value("Küche"));
        resolve(id, 0, "{\"%s\":0}".formatted(itemId(order, "Pizza"))).andExpect(status().isBadRequest());
        resolve(id, 0, "{\"%s\":2}".formatted(item)).andExpect(status().isBadRequest());
        resolve(id, 0, "{\"%s\":0}".formatted(item)).andExpect(status().isNoContent());
        resolve(id, 0, "{}").andExpect(status().isConflict());
        assertThat(amendments.count()).isEqualTo(1);
        assertThat(ticketItems(kitchen, order)).extracting(PreparationItem::productName).containsExactly("Pizza");
        mvc.perform(get(TABLE + "/orders")).andExpect(jsonPath("$[0].order.total").value(14.20));
        mvc.perform(get("/preparation-tickets/shortages?status=CORRECTED").with(staff("SERVICE")))
                .andExpect(jsonPath("$.content[0].items[0].remaining").value(0))
                .andExpect(jsonPath("$.content[0].decidedBy").isNotEmpty())
                .andExpect(jsonPath("$.content[0].decidedAt").isNotEmpty());
        advance(kitchen, order, Status.IN_PROGRESS);
        report(path, itemId(order, "Pizza")).andExpect(status().isConflict());
    }

    @Test
    void requiresAssignmentAndRejectsStaleDecisionsAfterEditOrWithdrawal() throws Exception {
        var order = order(TABLE, pasta, water);
        var path = "/preparation-tickets/" + ticket(kitchen, order).getId();
        var item = itemId(order, "Pasta");
        report(path, itemId(order, "Mineralwasser")).andExpect(status().isBadRequest());
        assign(kitchen);
        report(path, item).andExpect(status().isForbidden());
        assign(kitchen, "kitchen@gig.local");
        var id = id(report(path, item));
        mvc.perform(get("/preparation-tickets/shortages").with(staff("KITCHEN"))).andExpect(status().isForbidden());
        mvc.perform(post("/preparation-tickets/shortages/" + id + "/decision").with(staff("KITCHEN"))
                .contentType(MediaType.APPLICATION_JSON).content("{\"version\":0,\"remaining\":{}}"))
                .andExpect(status().isForbidden());
        var url = path + "/shortages/" + id + "?version=";
        mvc.perform(put(url + 0).with(staff("KITCHEN")).contentType(MediaType.APPLICATION_JSON)
                .content("{\"reason\":\"Kein Mehl\",\"itemIds\":[\"" + item + "\"]}")).andExpect(status().isNoContent());
        resolve(id, 0, "{}").andExpect(status().isConflict());
        mvc.perform(delete(url + 1).with(staff("BAR"))).andExpect(status().isForbidden());
        mvc.perform(delete(url + 1).with(staff("KITCHEN"))).andExpect(status().isNoContent());
        var next = id(report(path, item));
        resolve(id, 1, "{}").andExpect(status().isConflict());
        mvc.perform(get("/preparation-tickets/shortages?size=1&sort=DESC").with(staff("SERVICE")))
                .andExpect(jsonPath("$.content[0].id").value(next)).andExpect(jsonPath("$.page.totalPages").value(2));
        resolve(next, 0, "{}").andExpect(status().isNoContent());
        advance(kitchen, order, Status.IN_PROGRESS);
        assertThat(amendments.count()).isZero();
    }

    @Test
    void aPendingCorrectionCannotSilentlyOverrideTheHold() throws Exception {
        var order = order(TABLE, pasta, water);
        advance(bar, order, Status.IN_PROGRESS);
        var pending = id(amend(order, "Weniger", change(order, "Pasta", 0, null),
                change(order, "Mineralwasser", 0, null)));
        var item = itemId(order, "Pasta");
        var id = id(report("/preparation-tickets/" + ticket(kitchen, order).getId(), item));
        approve(bar, "BAR", order, pending).andExpect(status().isConflict());
        var remove = "{\"%s\":0}".formatted(item);
        resolve(id, 0, remove).andExpect(status().isConflict());
        mvc.perform(delete("/service/amendments/" + pending).with(staff("SERVICE"))).andExpect(status().isOk());
        resolve(id, 0, remove).andExpect(status().isNoContent());
        mvc.perform(get(TABLE + "/orders")).andExpect(jsonPath("$[0].order.total").value(3.20));
    }

    @Test
    void onlyOneConcurrentDecisionCanRemoveTheLastItem() throws Exception {
        var order = order(TABLE, pasta);
        var item = itemId(order, "Pasta");
        var id = id(report("/preparation-tickets/" + ticket(kitchen, order).getId(), item));
        var remove = "{\"%s\":0}".formatted(item);
        var other = new FutureTask<>(() -> resolve(id, 0, remove).andReturn().getResponse().getStatus());
        Thread.startVirtualThread(other);
        var status = resolve(id, 0, remove).andReturn().getResponse().getStatus();
        assertThat(List.of(status, other.get(10, TimeUnit.SECONDS))).containsExactlyInAnyOrder(204, 409);
        assertThat(amendments.count()).isEqualTo(1);
        assertThat(ticket(kitchen, order).getStatus()).isEqualTo(Status.CANCELLED);
    }

    @Test
    void excludesHeldTicketsFromNewAndExistingBatchSuggestions() throws Exception {
        var order = order(TABLE, pasta);
        order(OTHER_TABLE, pasta);
        var cook = new StaffUserDetails(accounts.findByEmail("kitchen@gig.local").orElseThrow());
        var station = kitchen.getId();
        var draft = batches.create(station, cook, batches.options(station, cook).candidates());
        report("/preparation-tickets/" + ticket(kitchen, order).getId(), itemId(order, "Pasta"))
                .andExpect(status().isCreated());
        assertThat(batches.options(station, cook).candidates()).isEmpty();
        mvc.perform(post("/preparation-stations/" + station + "/batches/" + draft.id() + "/approve?version=0")
                .with(user(cook))).andExpect(status().isConflict());
    }

    private ResultActions report(String path, String item) throws Exception {
        return mvc.perform(post(path + "/shortages").with(staff("KITCHEN")).contentType(MediaType.APPLICATION_JSON)
                .content("{\"reason\":\"Zutat fehlt\",\"itemIds\":[\"" + item + "\"]}"));
    }

    private ResultActions resolve(String id, int version, String remaining) throws Exception {
        return mvc.perform(post("/preparation-tickets/shortages/" + id + "/decision").with(staff("SERVICE"))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"version\":%d,\"remaining\":%s}".formatted(version, remaining)));
    }

    private void assertFound(String query, String... ids) throws Exception {
        String result = body(mvc.perform(get("/service/amendments" + query)).andExpect(status().isOk()));
        assertThat(JsonPath.<List<String>>read(result, "$.content[*].id")).containsExactly(ids);
    }

    // Orders one serving of each product and returns the order ID.
    private String order(String table, Product... ordered) throws Exception {
        for (var product : ordered) {
            mvc.perform(post(table + "/draft/items").contentType(MediaType.APPLICATION_JSON)
                            .content("{\"productId\":\"%s\",\"quantity\":1,\"note\":\"\",\"extras\":[]}"
                                    .formatted(product.getId())))
                    .andExpect(status().isCreated());
        }
        String version = JsonPath.read(body(mvc.perform(get(table + "/draft"))), "$.draft.version");
        return JsonPath.read(body(mvc.perform(post(table + "/orders").contentType(MediaType.APPLICATION_JSON)
                .content("{\"submissionKey\":\"%s\",\"cartVersion\":\"%s\"}".formatted(UUID.randomUUID(), version)))
                .andExpect(status().isCreated())), "$.order.id");
    }

    private ResultActions amend(String order, String reason, String... changes) throws Exception {
        return mvc.perform(post("/service/orders/" + order + "/amendments").with(staff("MANAGER"))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"reason\":\"%s\",\"changes\":[%s]}".formatted(reason, String.join(",", changes))));
    }

    private ResultActions edit(String id, int version, String reason, String change) throws Exception {
        return mvc.perform(put("/service/amendments/" + id).with(staff("MANAGER"))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"version\":%d,\"reason\":\"%s\",\"changes\":[%s]}".formatted(version, reason, change)));
    }

    private ResultActions awaiting(PreparationStation station, String role) throws Exception {
        return mvc.perform(get("/preparation-tickets/amendments?stationId=" + station.getId()).with(staff(role)));
    }

    private ResultActions approve(PreparationStation station, String role, String order, String id) throws Exception {
        return decide(station, role, order, id, "approval", "{\"version\":%d}".formatted(version(id)));
    }

    private ResultActions reject(PreparationStation station, String role, String order, String id, String reason)
            throws Exception {
        return decide(station, role, order, id, "rejection",
                "{\"version\":%d,\"reason\":\"%s\"}".formatted(version(id), reason));
    }

    private ResultActions decide(PreparationStation station, String role, String order, String id, String decision,
                                 String body) throws Exception {
        return mvc.perform(post("/preparation-tickets/%s/amendments/%s/%s"
                .formatted(ticket(station, order).getId(), id, decision))
                .with(staff(role)).contentType(MediaType.APPLICATION_JSON).content(body));
    }

    private int version(String id) {
        return amendments.findById(UUID.fromString(id)).orElseThrow().version.intValue();
    }

    // Amendments store the name of the account, which the mocked user of the class does not have.
    private RequestPostProcessor staff(String role) {
        return user(new StaffUserDetails(accounts.findByEmail(role.toLowerCase() + "@gig.local").orElseThrow()));
    }

    private PreparationStation station(String name, Type type, int capacity, String staff) {
        var station = stations.save(new PreparationStation(name, type, true, true, capacity));
        assign(station, staff);
        return station;
    }

    private void assign(PreparationStation station, String... staff) {
        transaction.executeWithoutResult(_ -> stations.findById(station.getId()).orElseThrow().assignStaff(
                Stream.of(staff).map(email -> accounts.findByEmail(email).orElseThrow()).toList()));
    }

    private String change(String order, String product, int quantity, String note) {
        return "{\"itemId\":\"%s\",\"quantity\":%d,\"note\":%s}"
                .formatted(itemId(order, product), quantity, note == null ? "null" : "\"" + note + "\"");
    }

    private String itemId(String order, String product) {
        return transaction.execute(_ -> orders.findById(UUID.fromString(order)).orElseThrow().items.stream()
                .filter(item -> item.productName.equals(product))
                .findFirst().orElseThrow().id.toString());
    }

    private static String body(ResultActions result) throws Exception {
        return result.andReturn().getResponse().getContentAsString();
    }

    private static String id(ResultActions result) throws Exception {
        return JsonPath.read(body(result), "$.id");
    }

    private PreparationTicket ticket(PreparationStation station, String order) {
        return tickets.findAll().stream()
                .filter(ticket -> ticket.getStation().getId().equals(station.getId()))
                .filter(ticket -> ticket.getOrderId().toString().equals(order))
                .findFirst().orElseThrow();
    }

    private List<PreparationItem> ticketItems(PreparationStation station, String order) {
        return transaction.execute(_ -> ticket(station, order).getItems());
    }

    private void advance(PreparationStation station, String order, Status status) {
        ticketService.changeStatus(ticket(station, order).getId(), EnumSet.allOf(Type.class), status);
    }

    private void updateProduct(Product product, String price, boolean available) {
        transaction.executeWithoutResult(_ -> {
            var current = products.findById(product.getId()).orElseThrow();
            current.update(current.getName(), null, new BigDecimal(price), ACTIVE, available, current.getCategory());
        });
    }

    private void pause(PreparationStation station) {
        transaction.executeWithoutResult(_ -> {
            var current = stations.findById(station.getId()).orElseThrow();
            current.update(current.getName(), current.getType(), true, false, current.getCapacity());
        });
    }
}
