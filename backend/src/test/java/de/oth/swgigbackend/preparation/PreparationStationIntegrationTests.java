package de.oth.swgigbackend.preparation;

import com.jayway.jsonpath.JsonPath;
import de.oth.swgigbackend.preparation.application.PreparationStationService;
import de.oth.swgigbackend.preparation.application.PreparationTicketService;
import de.oth.swgigbackend.preparation.application.PreparationTicketService.SubmittedItem;
import de.oth.swgigbackend.preparation.persistence.PreparationStationRepository;
import de.oth.swgigbackend.preparation.persistence.PreparationTicketRepository;
import de.oth.swgigbackend.preparation.persistence.RoutingRuleRepository;
import de.oth.swgigbackend.preparation.persistence.TicketReassignmentRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = "spring.datasource.url=jdbc:h2:mem:preparation-tests;DB_CLOSE_DELAY=-1")
@AutoConfigureMockMvc
class PreparationStationIntegrationTests {
    private static final String STATIONS = "/preparation-stations";
    private static final String RULES = "/station-routing-rules";

    @Autowired private MockMvc mvc;
    @Autowired private PreparationStationService service;
    @Autowired private PreparationStationRepository stations;
    @Autowired private RoutingRuleRepository rules;
    @Autowired private PreparationTicketRepository tickets;
    @Autowired private TicketReassignmentRepository reassignments;
    @Autowired private PreparationTicketService ticketService;
    @Autowired private TransactionTemplate transaction;

    @BeforeEach
    void clearStations() {
        reassignments.deleteAllInBatch();
        tickets.deleteAll();
        rules.deleteAllInBatch();
        stations.deleteAllInBatch();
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
        var product = UUID.randomUUID();
        var category = createCategory();
        createRule(kitchen, "CATEGORY", category);
        var productRule = createRule(bar, "PRODUCT", product);

        assertThat(service.resolveForOrder(product, category)).isEqualTo(bar);
        assertThat(service.resolveForOrder(product, null)).isEqualTo(bar);
        assertThat(service.resolveForOrder(UUID.randomUUID(), category)).isEqualTo(kitchen);

        mvc.perform(put(STATIONS + "/" + bar).contentType(MediaType.APPLICATION_JSON)
                        .content(stationRequest("Schänke", "BAR", false, 3)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.active").value(true))
                .andExpect(jsonPath("$.acceptingOrders").value(false));
        assertThatThrownBy(() -> service.resolveForOrder(product, category))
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
        assertThat(service.resolveForOrder(product, category)).isEqualTo(kitchen);
        assertThatThrownBy(() -> service.resolveForOrder(product, null))
                .isInstanceOfSatisfying(ResponseStatusException.class,
                        error -> assertThat(error.getReason()).contains("keine Station"));
    }

    @Test
    void rulesBelongToTheirStationAndConflictingWritesAreRejected() throws Exception {
        var kitchen = createStation("Küche", "KITCHEN");
        var bar = createStation("Schänke", "BAR");
        var product = UUID.randomUUID();
        var category = createCategory();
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
        assertThat(service.resolveForOrder(product, category)).isEqualTo(kitchen);
    }

    @Test
    void categoryRulesRequireACatalogCategoryAndPreserveArchivedAssignments() throws Exception {
        var kitchen = createStation("Küche", "KITCHEN");
        var category = createCategory();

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
        assertThatThrownBy(() -> service.resolveForOrder(UUID.randomUUID(), category))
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
        var mealProduct = UUID.randomUUID();
        var drinkProduct = UUID.randomUUID();
        createRule(kitchen, "CATEGORY", category);
        createRule(bar, "PRODUCT", drinkProduct);

        var meal = new SubmittedItem(UUID.randomUUID(), mealProduct, category);
        var dessert = new SubmittedItem(UUID.randomUUID(), UUID.randomUUID(), category);
        var drink = new SubmittedItem(UUID.randomUUID(), drinkProduct, null);
        var checkout = transaction.execute(status ->
                ticketService.createForOrder(UUID.randomUUID(), List.of(meal, dessert, drink)));
        assertThat(checkout).containsEntry(meal.orderItemId(), kitchen)
                .containsEntry(dessert.orderItemId(), kitchen).containsEntry(drink.orderItemId(), bar);
        var storedItems = transaction.execute(status -> tickets.findAll().stream()
                .map(ticket -> ticket.getOrderItemIds()).toList());
        assertThat(storedItems).containsExactlyInAnyOrder(
                Set.of(meal.orderItemId(), dessert.orderItemId()), Set.of(drink.orderItemId()));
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

        var anotherDrink = new SubmittedItem(UUID.randomUUID(), drinkProduct, null);
        var anotherMeal = new SubmittedItem(UUID.randomUUID(), mealProduct, category);
        assertThatThrownBy(() -> transaction.execute(status -> ticketService.createForOrder(
                UUID.randomUUID(), List.of(anotherDrink, anotherMeal))))
                .isInstanceOfSatisfying(ResponseStatusException.class,
                        error -> assertThat(error.getReason()).contains("Küche"));
        assertThat(tickets.count()).isEqualTo(2);

        var drinkOnly = transaction.execute(status ->
                ticketService.createForOrder(UUID.randomUUID(), List.of(anotherDrink)));
        assertThat(drinkOnly).containsEntry(anotherDrink.orderItemId(), bar);
        assertThat(tickets.count()).isEqualTo(3);
    }

    @Test
    void ticketCreationRollsBackWithCheckout() throws Exception {
        var bar = createStation("Schänke", "BAR");
        var product = UUID.randomUUID();
        createRule(bar, "PRODUCT", product);
        var item = new SubmittedItem(UUID.randomUUID(), product, null);

        assertThatThrownBy(() -> transaction.executeWithoutResult(status -> {
            ticketService.createForOrder(UUID.randomUUID(), List.of(item));
            throw new IllegalStateException("Checkout failed");
        })).isInstanceOf(IllegalStateException.class);

        assertThat(tickets.count()).isZero();
    }

    @Test
    void onlyManagersCanMoveTicketsAndRetriesKeepOneAuditEntry() throws Exception {
        var source = createStation("Zentralküche", "KITCHEN");
        var destination = createStation("Außenküche", "KITCHEN");
        var product = UUID.randomUUID();
        createRule(source, "PRODUCT", product);
        transaction.executeWithoutResult(status -> ticketService.createForOrder(UUID.randomUUID(),
                List.of(new SubmittedItem(UUID.randomUUID(), product, null))));
        UUID ticket = tickets.findAll().getFirst().getId();
        String path = "/preparation-tickets/" + ticket + "/station";
        String body = "{\"stationId\":\"" + destination + "\"}";

        mvc.perform(put(path).contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isForbidden());
        mvc.perform(put(path).contentType(MediaType.APPLICATION_JSON).content(body)
                        .principal(() -> "kitchen-staff").with(request -> {
                            request.addUserRole("KITCHEN");
                            return request;
                        }))
                .andExpect(status().isForbidden());
        assertThat(reassignments.count()).isZero();
        mvc.perform(get(STATIONS + "/" + source))
                .andExpect(jsonPath("$.station.openTickets").value(1));

        var managerMove = put(path).contentType(MediaType.APPLICATION_JSON).content(body)
                .principal(() -> "manager-01").with(request -> {
                    request.addUserRole("MANAGER");
                    return request;
                });
        mvc.perform(managerMove).andExpect(status().isNoContent());
        mvc.perform(managerMove).andExpect(status().isNoContent());

        assertThat(reassignments.findAll()).singleElement().satisfies(entry -> {
            assertThat(entry.getTicketId()).isEqualTo(ticket);
            assertThat(entry.getFromStationId()).isEqualTo(source);
            assertThat(entry.getToStationId()).isEqualTo(destination);
            assertThat(entry.getManager()).isEqualTo("manager-01");
            assertThat(entry.getMovedAt()).isNotNull();
        });
        mvc.perform(get(STATIONS + "/" + source)).andExpect(jsonPath("$.station.openTickets").value(0));
        mvc.perform(get(STATIONS + "/" + destination)).andExpect(jsonPath("$.station.openTickets").value(1));
        mvc.perform(delete(STATIONS + "/" + source)).andExpect(status().isNoContent());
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

    private UUID createCategory() throws Exception {
        var result = mvc.perform(post("/categories").contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"displayName":"Speisen","internalName":"%s","lifecycleStatus":"ACTIVE"}
                                """.formatted(UUID.randomUUID())))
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
