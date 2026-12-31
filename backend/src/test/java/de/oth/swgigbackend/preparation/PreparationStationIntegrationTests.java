package de.oth.swgigbackend.preparation;

import com.jayway.jsonpath.JsonPath;
import de.oth.swgigbackend.preparation.application.PreparationBatchService;
import de.oth.swgigbackend.preparation.application.PreparationStationService;
import de.oth.swgigbackend.preparation.application.PreparationTicketService;
import de.oth.swgigbackend.preparation.application.PreparationTicketService.TicketReady;
import de.oth.swgigbackend.preparation.domain.PreparationItem;
import de.oth.swgigbackend.preparation.domain.PreparationStation;
import de.oth.swgigbackend.preparation.domain.PreparationTicket;
import de.oth.swgigbackend.preparation.persistence.PreparationStationRepository;
import de.oth.swgigbackend.preparation.persistence.PreparationTicketRepository;
import de.oth.swgigbackend.preparation.persistence.RoutingRuleRepository;
import de.oth.swgigbackend.preparation.persistence.TicketReassignmentRepository;
import de.oth.swgigbackend.security.StaffUserDetails;
import de.oth.swgigbackend.security.WithManagerSession;
import de.oth.swgigbackend.staff.persistence.StaffRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.event.ApplicationEvents;
import org.springframework.test.context.event.RecordApplicationEvents;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.server.ResponseStatusException;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.anonymous;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@RecordApplicationEvents
@SpringBootTest(properties = "spring.datasource.url=jdbc:h2:mem:preparation-tests;DB_CLOSE_DELAY=-1")
@AutoConfigureMockMvc
@ActiveProfiles("demo-accounts")
@WithManagerSession
class PreparationStationIntegrationTests {
    private static final String STATIONS = "/preparation-stations";
    private static final String RULES = "/station-routing-rules";
    private static final String TICKETS = "/preparation-tickets";

    @Autowired private MockMvc mvc;
    @Autowired private PreparationStationService service;
    @Autowired private PreparationStationRepository stations;
    @Autowired private StaffRepository accounts;
    @Autowired private RoutingRuleRepository rules;
    @Autowired private PreparationTicketRepository tickets;
    @Autowired private TicketReassignmentRepository reassignments;
    @Autowired private PreparationTicketService ticketService;
    @Autowired private PreparationBatchService batches;
    @Autowired private TransactionTemplate transaction;

    @BeforeEach
    void clearStations() {
        reassignments.deleteAllInBatch();
        tickets.deleteAll();
        rules.deleteAllInBatch();
        stations.deleteAll();
    }

    @Test
    void onlyManagersCanChangeStationsAndRules() throws Exception {
        var station = createStation("Küche", "KITCHEN");
        var rule = createRule(station, "CATEGORY", createCategory());

        mvc.perform(get(STATIONS).with(anonymous())).andExpect(status().isUnauthorized());
        mvc.perform(get(STATIONS).with(staff("KITCHEN"))).andExpect(status().isOk());
        mvc.perform(get(STATIONS + "/" + station).with(staff("KITCHEN"))).andExpect(status().isOk());
        mvc.perform(get(RULES + "/products").with(staff("SERVICE"))).andExpect(status().isOk());
        mvc.perform(get(STATIONS + "/" + UUID.randomUUID()).with(staff("BAR")))
                .andExpect(status().isNotFound()).andExpect(jsonPath("$.detail").exists());

        mvc.perform(delete(STATIONS + "/" + station).with(staff("KITCHEN"))).andExpect(status().isForbidden());
        mvc.perform(delete(RULES + "/" + rule).with(staff("SERVICE"))).andExpect(status().isForbidden());
    }

    @Test
    void onlyAssignedStaffAndManagersCanChangeAvailability() throws Exception {
        var cook = new StaffUserDetails(accounts.findByEmail("kitchen@gig.local").orElseThrow());
        var manager = new StaffUserDetails(accounts.findByEmail("manager@gig.local").orElseThrow());
        var kitchen = createStation("Küche", "KITCHEN");
        var other = createStation("Außenküche", "KITCHEN");
        var path = STATIONS + "/" + kitchen;
        var assignment = """
                {"name":"Küche","type":"KITCHEN","active":true,"acceptingOrders":true,"capacity":2,"staffIds":%s}
                """;
        var assigned = assignment.formatted("[\"" + cook.getId() + "\"]");
        mvc.perform(get(STATIONS + "/staff").with(user(cook))).andExpect(status().isForbidden());
        mvc.perform(put(path).with(user(cook)).contentType(MediaType.APPLICATION_JSON).content(assigned))
                .andExpect(status().isForbidden());
        mvc.perform(put(path).contentType(MediaType.APPLICATION_JSON).content(assigned)).andExpect(status().isOk());
        mvc.perform(get(path).with(user(cook))).andExpect(jsonPath("$.staffIds").isEmpty());

        var pause = """
                {"acceptingOrders":false,"capacity":3}
                """;
        var availability = STATIONS + "/{id}/availability";
        mvc.perform(put(availability, other).with(user(cook)).contentType(MediaType.APPLICATION_JSON).content(pause))
                .andExpect(status().isForbidden());
        mvc.perform(put(availability, other).with(user(manager)).contentType(MediaType.APPLICATION_JSON).content(pause))
                .andExpect(status().isNoContent());
        mvc.perform(put(availability, kitchen).with(user(cook)).contentType(MediaType.APPLICATION_JSON).content(pause))
                .andExpect(status().isNoContent());
        mvc.perform(get(TICKETS + "/open").param("stationId", kitchen.toString()).with(user(cook)))
                .andExpect(jsonPath("$.canChangeAvailability").value(true))
                .andExpect(jsonPath("$.station.acceptingOrders").value(false))
                .andExpect(jsonPath("$.station.capacity").value(3));

        mvc.perform(put(path).contentType(MediaType.APPLICATION_JSON).content(assignment.formatted("[]")))
                .andExpect(status().isOk());
        mvc.perform(put(availability, kitchen).with(user(cook)).contentType(MediaType.APPLICATION_JSON).content(pause))
                .andExpect(status().isForbidden());
    }

    @Test
    void searchesPagesEditsAndDeactivatesStations() throws Exception {
        var station = createStation("  Zentralküche  ", "KITCHEN");
        createStation("Außenküche", "KITCHEN");
        createStation("Schänke", "BAR");

        mvc.perform(get(STATIONS).param("type", "KITCHEN").param("active", "true")
                        .param("name", "KÜCHE").param("size", "1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content.length()").value(1))
                .andExpect(jsonPath("$.content[0].name").value("Außenküche"))
                .andExpect(jsonPath("$.page.totalPages").value(2));
        mvc.perform(get(STATIONS).param("type", "KITCHEN").param("size", "1").param("page", "1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].name").value("Zentralküche"));
        mvc.perform(get(STATIONS).param("name", "%"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content").isEmpty());

        mvc.perform(put(STATIONS + "/" + station).contentType(MediaType.APPLICATION_JSON)
                        .content(stationRequest("Küche", "KITCHEN", true, 6)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.capacity").value(6));
        mvc.perform(delete(STATIONS + "/" + station)).andExpect(status().isNoContent());
        mvc.perform(get(STATIONS).param("active", "false"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content.length()").value(1))
                .andExpect(jsonPath("$.content[0].id").value(station.toString()))
                .andExpect(jsonPath("$.content[0].name").value("Küche"))
                .andExpect(jsonPath("$.content[0].acceptingOrders").value(false));
    }

    @Test
    void productRuleWinsAndClosedStationDoesNotFallBackToCategory() throws Exception {
        var kitchen = createStation("Küche", "KITCHEN");
        var bar = createStation("Schänke", "BAR");
        var category = createCategory();
        var product = createProduct(category);
        var otherProduct = createProduct(category);
        createRule(kitchen, "CATEGORY", category);
        var productRule = createRule(bar, "PRODUCT", product);

        assertThat(service.resolveForOrder(product)).isEqualTo(bar);
        assertThat(service.resolveForOrder(otherProduct)).isEqualTo(kitchen);

        mvc.perform(put(STATIONS + "/" + bar).contentType(MediaType.APPLICATION_JSON)
                        .content(stationRequest("Schänke", "BAR", false, 3)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.active").value(true))
                .andExpect(jsonPath("$.acceptingOrders").value(false));
        assertThatThrownBy(() -> service.resolveForOrder(product))
                .isInstanceOfSatisfying(ResponseStatusException.class, error -> {
                    assertThat(error.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
                    assertThat(error.getReason()).contains("Schänke");
                });
        mvc.perform(get(STATIONS + "/" + bar))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.routingRules[0].id").value(productRule.toString()));

        mvc.perform(put(RULES + "/" + productRule).contentType(MediaType.APPLICATION_JSON)
                        .content(ruleRequest(bar, "PRODUCT", product, false)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.active").value(false));
        assertThat(service.resolveForOrder(product)).isEqualTo(kitchen);
    }

    @Test
    void rulesBelongToTheirStationAndConflictingWritesAreRejected() throws Exception {
        var kitchen = createStation("Küche", "KITCHEN");
        var bar = createStation("Schänke", "BAR");
        var category = createCategory();
        var product = createProduct(category);
        var rule = createRule(kitchen, "PRODUCT", product);
        createRule(kitchen, "CATEGORY", category);

        mvc.perform(post(RULES).contentType(MediaType.APPLICATION_JSON)
                        .content(ruleRequest(bar, "PRODUCT", product, true)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.detail").value("Für dieses Produkt oder diese Kategorie gibt es bereits eine Zuordnung."));
        mvc.perform(get(STATIONS + "/" + kitchen))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.routingRules.length()").value(2));
        mvc.perform(get(STATIONS).param("targetId", product.toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content.length()").value(1))
                .andExpect(jsonPath("$.content[0].id").value(kitchen.toString()));

        mvc.perform(put(RULES + "/" + rule).contentType(MediaType.APPLICATION_JSON)
                        .content(ruleRequest(bar, "PRODUCT", product, true)))
                .andExpect(status().isOk());
        mvc.perform(get(STATIONS + "/" + bar))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.routingRules[0].id").value(rule.toString()));
        mvc.perform(delete(RULES + "/" + rule)).andExpect(status().isNoContent());
        assertThat(service.resolveForOrder(product)).isEqualTo(kitchen);
    }

    @Test
    void unknownAndArchivedProductsCannotBeAssignedOrRouted() throws Exception {
        var kitchen = createStation("Küche", "KITCHEN");
        var category = createCategory();
        var product = createProduct(category);
        createRule(kitchen, "CATEGORY", category);
        mvc.perform(post(RULES).contentType(MediaType.APPLICATION_JSON)
                        .content(ruleRequest(kitchen, "PRODUCT", UUID.randomUUID(), true)))
                .andExpect(status().isNotFound());
        var rule = createRule(kitchen, "PRODUCT", product);
        mvc.perform(delete("/products/" + product)).andExpect(status().isNoContent());
        mvc.perform(put(RULES + "/" + rule).contentType(MediaType.APPLICATION_JSON)
                        .content(ruleRequest(kitchen, "PRODUCT", product, true)))
                .andExpect(status().isConflict());
        assertThatThrownBy(() -> service.resolveForOrder(product))
                .isInstanceOf(ResponseStatusException.class);
        mvc.perform(put(RULES + "/" + rule).contentType(MediaType.APPLICATION_JSON)
                        .content(ruleRequest(kitchen, "PRODUCT", product, false)))
                .andExpect(status().isOk());
    }

    @Test
    void categoryRulesRequireACatalogCategoryAndPreserveArchivedAssignments() throws Exception {
        var kitchen = createStation("Küche", "KITCHEN");
        var category = createCategory();
        var product = createProduct(category);

        mvc.perform(post(RULES).contentType(MediaType.APPLICATION_JSON)
                        .content(ruleRequest(kitchen, "CATEGORY", UUID.randomUUID(), true)))
                .andExpect(status().isNotFound());
        var rule = createRule(kitchen, "CATEGORY", category);

        mvc.perform(delete("/categories/" + category)).andExpect(status().isNoContent());
        mvc.perform(put(RULES + "/" + rule).contentType(MediaType.APPLICATION_JSON)
                        .content(ruleRequest(kitchen, "CATEGORY", category, true)))
                .andExpect(status().isConflict());
        mvc.perform(get(STATIONS + "/" + kitchen))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.routingRules[0].targetId").value(category.toString()));
        assertThatThrownBy(() -> service.resolveForOrder(product))
                .isInstanceOfSatisfying(ResponseStatusException.class,
                        error -> assertThat(error.getStatusCode()).isEqualTo(HttpStatus.CONFLICT));
        mvc.perform(put(RULES + "/" + rule).contentType(MediaType.APPLICATION_JSON)
                        .content(ruleRequest(kitchen, "CATEGORY", category, false)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.active").value(false));
    }

    @Test
    void routesMixedOrdersAndKeepsExistingTicketsWhenAStationPauses() throws Exception {
        var kitchen = createStation("Küche", "KITCHEN");
        var bar = createStation("Schänke", "BAR");
        var category = createCategory();
        var mealProduct = createProduct(category);
        var drinkProduct = createProduct(category);
        createRule(kitchen, "CATEGORY", category);
        createRule(bar, "PRODUCT", drinkProduct);

        var meal = item(mealProduct);
        var dessert = item(createProduct(category));
        var drink = item(drinkProduct);
        var checkout = transaction.execute(status ->
                ticketService.createForOrder(UUID.randomUUID(), "5", List.of(meal, dessert, drink)));
        assertThat(checkout).containsEntry(meal.orderItemId(), kitchen)
                .containsEntry(dessert.orderItemId(), kitchen).containsEntry(drink.orderItemId(), bar);
        var storedItems = transaction.execute(status -> tickets.findAll().stream()
                .map(ticket -> ticket.getItems()).toList());
        assertThat(storedItems).containsExactlyInAnyOrder(
                List.of(meal, dessert), List.of(drink));
        mvc.perform(get(STATIONS)).andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].openTickets").value(1))
                .andExpect(jsonPath("$.content[1].openTickets").value(1));

        mvc.perform(put(STATIONS + "/" + kitchen).contentType(MediaType.APPLICATION_JSON)
                        .content(stationRequest("Küche", "KITCHEN", false, 1)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.acceptingOrders").value(false))
                .andExpect(jsonPath("$.openTickets").value(1));
        mvc.perform(delete(STATIONS + "/" + kitchen))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.detail").value("Die Station kann erst ohne offene Aufträge deaktiviert werden."));
        mvc.perform(put(STATIONS + "/" + kitchen).contentType(MediaType.APPLICATION_JSON)
                        .content(stationRequest("Küche", "KITCHEN", false, false, 1)))
                .andExpect(status().isConflict());
        mvc.perform(get(STATIONS + "/" + kitchen))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.station.active").value(true))
                .andExpect(jsonPath("$.station.openTickets").value(1));

        var anotherDrink = item(drinkProduct);
        var anotherMeal = item(mealProduct);
        assertThatThrownBy(() -> transaction.execute(status -> ticketService.createForOrder(
                UUID.randomUUID(), "5", List.of(anotherDrink, anotherMeal))))
                .isInstanceOfSatisfying(ResponseStatusException.class,
                        error -> assertThat(error.getReason()).contains("Küche"));
        assertThat(tickets.count()).isEqualTo(2);

        var drinkOnly = transaction.execute(status ->
                ticketService.createForOrder(UUID.randomUUID(), "5", List.of(anotherDrink)));
        assertThat(drinkOnly).containsEntry(anotherDrink.orderItemId(), bar);
        assertThat(tickets.count()).isEqualTo(3);
    }

    @Test
    void stationsPrepareIndependentlyAndOnlyServiceCanDeliver(ApplicationEvents events) throws Exception {
        var kitchen = createStation("Küche", "KITCHEN");
        var bar = createStation("Bar", "BAR");
        var category = createCategory();
        var meal = item(createProduct(category));
        var drink = new PreparationItem(UUID.randomUUID(), createProduct(category, "Bier"), "Bier", 1, null, null);
        createRule(kitchen, "CATEGORY", category);
        createRule(bar, "PRODUCT", drink.productId());
        transaction.executeWithoutResult(tx ->
                ticketService.createForOrder(UUID.randomUUID(), "5", List.of(meal, drink)));

        mvc.perform(get(TICKETS + "/stations").with(anonymous())).andExpect(status().isUnauthorized());
        mvc.perform(get(TICKETS + "/stations").with(staff("BAR")))
                .andExpect(jsonPath("$.stations.length()").value(1))
                .andExpect(jsonPath("$.stations[0].id").value(bar.toString()));
        mvc.perform(get(TICKETS).param("stationId", kitchen.toString()).with(staff("BAR")))
                .andExpect(status().isForbidden());
        var ticket = tickets.findAll().stream().filter(t -> t.getStation().getId().equals(bar))
                .findFirst().orElseThrow();
        String path = TICKETS + "/" + ticket.getId();
        mvc.perform(changeStatus(path, "KITCHEN", "IN_PROGRESS")).andExpect(status().isForbidden());
        mvc.perform(changeStatus(path, "BAR", "READY")).andExpect(status().isConflict());
        mvc.perform(put(path + "/priority").with(staff("BAR")).contentType(MediaType.APPLICATION_JSON)
                .content("{\"urgent\":true}")).andExpect(status().isNoContent());
        mvc.perform(changeStatus(path, "BAR", "IN_PROGRESS")).andExpect(status().isNoContent());
        mvc.perform(delete(path).with(staff("BAR")).contentType(MediaType.APPLICATION_JSON)
                .content("{\"reason\":\"Ausverkauft\"}")).andExpect(status().isConflict());
        mvc.perform(changeStatus(path, "BAR", "READY")).andExpect(status().isNoContent());
        mvc.perform(changeStatus(path, "BAR", "READY")).andExpect(status().isNoContent());
        assertThat(events.stream(TicketReady.class))
                .containsExactly(new TicketReady(ticket.getId(), ticket.getOrderId(), "5", "Bar"));
        mvc.perform(get(TICKETS + "/ready").param("tableName", "5").with(staff("SERVICE")))
                .andExpect(jsonPath("$.content.length()").value(1))
                .andExpect(jsonPath("$.content[0].urgent").value(true))
                .andExpect(jsonPath("$.content[0].stationName").value("Bar"))
                .andExpect(jsonPath("$.content[0].items[0].orderItemId").value(drink.orderItemId().toString()));
        mvc.perform(changeStatus(path, "BAR", "DELIVERED")).andExpect(status().isForbidden());
        mvc.perform(changeStatus(path, "SERVICE", "DELIVERED")).andExpect(status().isNoContent());
        mvc.perform(changeStatus(path, "SERVICE", "DELIVERED")).andExpect(status().isNoContent());
        var progress = TICKETS + "/orders/" + ticket.getOrderId() + "/status";
        mvc.perform(get(progress).with(staff("BAR"))).andExpect(status().isForbidden());
        mvc.perform(get(progress).with(staff("SERVICE"))).andExpect(jsonPath("$.status").value("IN_PROGRESS"));
        mvc.perform(get(TICKETS).param("stationId", bar.toString()).param("status", "DELIVERED").with(staff("BAR")))
                .andExpect(jsonPath("$.content.length()").value(1));
        mvc.perform(get(TICKETS).param("stationId", kitchen.toString()).with(staff("KITCHEN")))
                .andExpect(jsonPath("$.content[0].status").value("QUEUED"));

        var food = tickets.findAll().stream().filter(t -> t.getStation().getId().equals(kitchen))
                .findFirst().orElseThrow();
        mvc.perform(delete(TICKETS + "/" + food.getId()).with(staff("KITCHEN"))
                .contentType(MediaType.APPLICATION_JSON).content("{\"reason\":\"Ausverkauft\"}"))
                .andExpect(status().isNoContent());
        mvc.perform(get(progress).with(staff("SERVICE"))).andExpect(jsonPath("$.status").value("DELIVERED"));
    }

    @Test
    void managerPriorityNeedsAReasonAndOnlyReordersTheOpenQueue() throws Exception {
        var station = createStation("Küche", "KITCHEN");
        var product = createProduct(createCategory());
        createRule(station, "PRODUCT", product);
        for (String table : List.of("1", "2")) {
            transaction.executeWithoutResult(tx ->
                    ticketService.createForOrder(UUID.randomUUID(), table, List.of(item(product))));
        }
        var id = tickets.findAll().stream().filter(t -> t.getTableName().equals("2"))
                .findFirst().orElseThrow().getId();
        var path = TICKETS + "/" + id + "/priority";
        var manager = put(path).with(staff("MANAGER")).contentType(MediaType.APPLICATION_JSON);
        mvc.perform(manager.content("{\"urgent\":true,\"reason\":\"  \"}")).andExpect(status().isBadRequest());
        String change = "{\"urgent\":true,\"reason\":\" Vorspeise fehlt \"}";
        mvc.perform(put(path).with(staff("SERVICE")).contentType(MediaType.APPLICATION_JSON).content(change))
                .andExpect(status().isForbidden());
        mvc.perform(manager.content(change)).andExpect(status().isNoContent());
        mvc.perform(get(TICKETS + "/open").with(staff("KITCHEN")).param("stationId", station.toString()))
                .andExpect(jsonPath("$.content[0].tableName").value("2"))
                .andExpect(jsonPath("$.content[0].status").value("QUEUED"));
        mvc.perform(get(TICKETS).with(staff("MANAGER")).param("stationId", station.toString()))
                .andExpect(jsonPath("$.content[0].tableName").value("1"));
        var changes = transaction.execute(tx -> tickets.findById(id).orElseThrow().getPriorityChanges());
        assertThat(changes).singleElement().satisfies(entry -> {
            assertThat(entry.urgent()).isTrue();
            assertThat(entry.reason()).isEqualTo("Vorspeise fehlt");
            assertThat(entry.changedBy()).isEqualTo("employee-01");
            assertThat(entry.changedAt()).isNotNull();
        });
    }

    @Test
    void searchesOldestFirstAndKeepsCancelledTicketsWithTheirReason() throws Exception {
        var kitchen = createStation("Küche", "KITCHEN");
        var product = createProduct(createCategory());
        createRule(kitchen, "PRODUCT", product);
        for (String table : List.of("Terrasse 2", "Terrasse 1", "Innen")) {
            transaction.executeWithoutResult(tx ->
                    ticketService.createForOrder(UUID.randomUUID(), table, List.of(item(product))));
        }
        var result = mvc.perform(get(TICKETS).with(staff("KITCHEN")).param("stationId", kitchen.toString())
                        .param("tableName", "terrasse").param("size", "1").param("status", "QUEUED,IN_PROGRESS"))
                .andExpect(jsonPath("$.page.totalPages").value(2))
                .andExpect(jsonPath("$.content[0].tableName").value("Terrasse 2"))
                .andExpect(jsonPath("$.content[0].openMinutes").value(0))
                .andExpect(jsonPath("$.content[0].items[0].extras").value("Parmesan"))
                .andReturn().getResponse().getContentAsString();
        String id = JsonPath.read(result, "$.content[0].id");
        String submitted = JsonPath.read(result, "$.content[0].submittedAt");
        var cancel = delete(TICKETS + "/" + id).with(staff("KITCHEN")).contentType(MediaType.APPLICATION_JSON);
        mvc.perform(cancel.content("{\"reason\":\"  \"}")).andExpect(status().isBadRequest());
        mvc.perform(cancel.content("{\"reason\":\" Mehl fehlt \"}")).andExpect(status().isNoContent());
        String orderId = JsonPath.read(result, "$.content[0].orderId");
        mvc.perform(get(TICKETS + "/orders/" + orderId + "/status").with(staff("SERVICE")))
                .andExpect(jsonPath("$.status").value("CANCELLED"));
        mvc.perform(get(TICKETS + "/open").with(staff("BAR")).param("stationId", kitchen.toString()))
                .andExpect(status().isForbidden());
        mvc.perform(get(TICKETS + "/open").with(staff("KITCHEN")).param("stationId", kitchen.toString()))
                .andExpect(jsonPath("$.station.capacity").value(1))
                .andExpect(jsonPath("$.station.openTickets").value(2))
                .andExpect(jsonPath("$.page.totalElements").value(2))
                .andExpect(jsonPath("$.content.length()").value(2))
                .andExpect(jsonPath("$.content[0].tableName").value("Terrasse 1"));
        mvc.perform(get(TICKETS).with(staff("KITCHEN")).param("stationId", kitchen.toString())
                        .param("status", "CANCELLED").param("from", submitted))
                .andExpect(jsonPath("$.content[0].cancellationReason").value("Mehl fehlt"))
                .andExpect(jsonPath("$.content[0].openMinutes").doesNotExist());
        mvc.perform(get(TICKETS).with(staff("KITCHEN")).param("stationId", kitchen.toString()).param("until", submitted))
                .andExpect(jsonPath("$.content").isEmpty());
        mvc.perform(get(TICKETS).with(staff("KITCHEN")).param("stationId", kitchen.toString())
                        .param("from", submitted).param("until", Instant.EPOCH.toString()))
                .andExpect(status().isBadRequest());
    }

    @Test
    void ticketCreationRollsBackWithCheckout() throws Exception {
        var bar = createStation("Schänke", "BAR");
        var product = createProduct(createCategory());
        createRule(bar, "PRODUCT", product);
        var item = item(product);

        assertThatThrownBy(() -> transaction.executeWithoutResult(status -> {
            ticketService.createForOrder(UUID.randomUUID(), "5", List.of(item));
            throw new IllegalStateException("Checkout failed");
        })).isInstanceOf(IllegalStateException.class);

        assertThat(tickets.count()).isZero();
    }

    @Test
    void onlyManagersCanMoveTicketsAndRetriesKeepOneAuditEntry() throws Exception {
        var source = createStation("Zentralküche", "KITCHEN");
        var destination = createStation("Außenküche", "KITCHEN");
        var product = createProduct(createCategory());
        createRule(source, "PRODUCT", product);
        transaction.executeWithoutResult(status -> ticketService.createForOrder(UUID.randomUUID(), "5",
                List.of(item(product))));
        UUID ticket = tickets.findAll().getFirst().getId();
        String path = "/preparation-tickets/" + ticket + "/station";
        String body = "{\"stationId\":\"" + destination + "\"}";

        mvc.perform(put(path).contentType(MediaType.APPLICATION_JSON).content(body).with(anonymous()))
                .andExpect(status().isUnauthorized());
        mvc.perform(put(path).contentType(MediaType.APPLICATION_JSON).content(body).with(staff("KITCHEN")))
                .andExpect(status().isForbidden());
        assertThat(reassignments.count()).isZero();
        mvc.perform(get(STATIONS + "/" + source))
                .andExpect(jsonPath("$.station.openTickets").value(1));

        var managerMove = put(path).contentType(MediaType.APPLICATION_JSON).content(body).with(staff("MANAGER"));
        mvc.perform(managerMove).andExpect(status().isNoContent());
        mvc.perform(managerMove).andExpect(status().isNoContent());

        assertThat(reassignments.findAll()).singleElement().satisfies(entry -> {
            assertThat(entry.getTicketId()).isEqualTo(ticket);
            assertThat(entry.getFromStationId()).isEqualTo(source);
            assertThat(entry.getToStationId()).isEqualTo(destination);
            assertThat(entry.getManager()).isEqualTo("employee-01");
            assertThat(entry.getMovedAt()).isNotNull();
        });
        mvc.perform(get(STATIONS + "/" + source)).andExpect(jsonPath("$.station.openTickets").value(0));
        mvc.perform(get(STATIONS + "/" + destination)).andExpect(jsonPath("$.station.openTickets").value(1));
        mvc.perform(delete(STATIONS + "/" + source)).andExpect(status().isNoContent());
    }

    @Test
    void batchCandidatesFollowQueuePriorityAndNeverMixProducts() {
        var manager = new StaffUserDetails(accounts.findByEmail("manager@gig.local").orElseThrow());
        var station = stations.save(new PreparationStation("Küche", PreparationStation.Type.KITCHEN, true, true, 3));
        var pasta = UUID.randomUUID();
        var soup = UUID.randomUUID();
        var now = Instant.now();
        for (int i = 1; i <= 2; i++) {
            var items = List.of(new PreparationItem(UUID.randomUUID(), pasta, "Pasta", 1, null, null),
                    new PreparationItem(UUID.randomUUID(), soup, "Suppe", 1, null, null));
            tickets.save(new PreparationTicket(UUID.randomUUID(), "A", now.minusSeconds(i), station, items));
        }

        assertThat(batches.options(station.getId(), manager).candidates())
                .extracting(c -> c.productId()).containsExactly(pasta, pasta);
        var urgent = new PreparationTicket(UUID.randomUUID(), "B", now, station,
                List.of(new PreparationItem(UUID.randomUUID(), soup, "Suppe", 1, null, null)));
        urgent.changePriority(true, "Vorspeise", "Leitung");
        tickets.save(urgent);
        assertThat(batches.options(station.getId(), manager).candidates())
                .extracting(c -> c.productId()).containsExactly(soup, soup, soup);
    }

    @Test
    void plansCannotReuseItemsOrRemoveStartedWork() throws Exception {
        var cook = new StaffUserDetails(accounts.findByEmail("kitchen@gig.local").orElseThrow());
        var manager = new StaffUserDetails(accounts.findByEmail("manager@gig.local").orElseThrow());
        var product = createProduct(createCategory());
        var station = createStation("Küche", "KITCHEN");
        createRule(station, "PRODUCT", product);
        var path = STATIONS + "/" + station + "/batches";
        mvc.perform(get(path).with(user(cook))).andExpect(status().isForbidden());
        var assignment = """
                {"name":"Küche","type":"KITCHEN","active":true,"acceptingOrders":true,"capacity":2,"staffIds":["%s"]}
                """.formatted(cook.getId());
        mvc.perform(put(STATIONS + "/" + station).contentType(MediaType.APPLICATION_JSON).content(assignment))
                .andExpect(status().isOk());
        for (String table : List.of("A", "B")) {
            var item = new PreparationItem(UUID.randomUUID(), product, "Pasta", 1, null, null);
            transaction.executeWithoutResult(tx -> ticketService.createForOrder(UUID.randomUUID(), table, List.of(item)));
        }

        mvc.perform(get(path).with(staff("SERVICE"))).andExpect(status().isForbidden());
        var items = batches.options(station, cook).candidates();
        var first = batches.create(station, cook, items);
        var second = batches.create(station, cook, items);
        mvc.perform(post(path + "/" + first.id() + "/approve?version=0").with(user(cook)))
                .andExpect(status().isNoContent());
        mvc.perform(post(path + "/" + second.id() + "/approve?version=0").with(user(manager)))
                .andExpect(status().isConflict());
        var item = first.items().getFirst();
        var remove = path + "/" + first.id() + "/items/" + item.itemId() + "?version=1";
        mvc.perform(delete(remove).with(user(cook))).andExpect(status().isForbidden());
        mvc.perform(changeStatus(TICKETS + "/" + item.ticketId(), "KITCHEN", "IN_PROGRESS"))
                .andExpect(status().isNoContent());
        mvc.perform(delete(remove).with(user(manager))).andExpect(status().isConflict());
    }

    @Test
    void rejectsInvalidInputAndUnknownStations() throws Exception {
        mvc.perform(get(STATIONS).param("page", "-1")).andExpect(status().isBadRequest());
        mvc.perform(get(STATIONS).param("size", "51")).andExpect(status().isBadRequest());
        mvc.perform(post(STATIONS).contentType(MediaType.APPLICATION_JSON)
                        .content(stationRequest("Küche", "KITCHEN", true, 0)))
                .andExpect(status().isBadRequest());
        mvc.perform(post(RULES).contentType(MediaType.APPLICATION_JSON)
                        .content(ruleRequest(UUID.randomUUID(), "PRODUCT", UUID.randomUUID(), true)))
                .andExpect(status().isNotFound());
    }

    private MockHttpServletRequestBuilder changeStatus(String path, String role, String value) {
        return put(path + "/status").with(staff(role)).contentType(MediaType.APPLICATION_JSON)
                .content("{\"status\":\"" + value + "\"}");
    }

    private RequestPostProcessor staff(String role) {
        return user("employee-01").roles(role);
    }

    private PreparationItem item(UUID product) {
        return new PreparationItem(UUID.randomUUID(), product, "Pasta", 2, "Parmesan", "Ohne Knoblauch");
    }

    private UUID createCategory() throws Exception {
        var result = mvc.perform(post("/categories").contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"displayName":"Speisen","internalName":"%s","lifecycleStatus":"ACTIVE"}
                                """.formatted(UUID.randomUUID())))
                .andExpect(status().isOk()).andReturn();
        return UUID.fromString(JsonPath.read(result.getResponse().getContentAsString(), "$.id"));
    }

    private UUID createProduct(UUID category) throws Exception {
        return createProduct(category, "Pasta");
    }

    private UUID createProduct(UUID category, String name) throws Exception {
        var result = mvc.perform(post("/products").contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"name":"%s","price":12,"lifecycleStatus":"ACTIVE","available":true,"categoryId":"%s"}
                                """.formatted(name, category)))
                .andExpect(status().isOk()).andReturn();
        return UUID.fromString(JsonPath.read(result.getResponse().getContentAsString(), "$.id"));
    }

    private UUID createStation(String name, String type) throws Exception {
        var result = mvc.perform(post(STATIONS).contentType(MediaType.APPLICATION_JSON)
                        .content(stationRequest(name, type, true, 1)))
                .andExpect(status().isCreated()).andReturn();
        return UUID.fromString(JsonPath.read(result.getResponse().getContentAsString(), "$.id"));
    }

    private UUID createRule(UUID station, String type, UUID target) throws Exception {
        var result = mvc.perform(post(RULES).contentType(MediaType.APPLICATION_JSON)
                        .content(ruleRequest(station, type, target, true)))
                .andExpect(status().isCreated()).andReturn();
        return UUID.fromString(JsonPath.read(result.getResponse().getContentAsString(), "$.id"));
    }

    private String stationRequest(String name, String type, boolean acceptingOrders, int capacity) {
        return stationRequest(name, type, true, acceptingOrders, capacity);
    }

    private String stationRequest(String name, String type, boolean active, boolean acceptingOrders, int capacity) {
        return """
                {"name":"%s","type":"%s","active":%s,"acceptingOrders":%s,"capacity":%s}
                """.formatted(name, type, active, acceptingOrders, capacity);
    }

    private String ruleRequest(UUID station, String type, UUID target, boolean active) {
        return """
                {"stationId":"%s","targetType":"%s","targetId":"%s","active":%s}
                """.formatted(station, type, target, active);
    }
}
