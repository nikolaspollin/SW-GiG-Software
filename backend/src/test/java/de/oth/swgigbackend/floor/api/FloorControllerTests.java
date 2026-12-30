package de.oth.swgigbackend.floor.api;

import de.oth.swgigbackend.floor.domain.Room;
import de.oth.swgigbackend.floor.persistence.DiningTableRepository;
import de.oth.swgigbackend.floor.persistence.RoomRepository;
import de.oth.swgigbackend.security.WithManagerSession;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.json.JsonMapper;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.hamcrest.Matchers.endsWith;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doReturn;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.anonymous;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

// HTTP integration tests for rooms and their tables: 1:N API, validation, search, retiring and permissions.
@SpringBootTest(properties = "spring.datasource.url=jdbc:h2:mem:floor-tests;DB_CLOSE_DELAY=-1")
@AutoConfigureMockMvc
@WithManagerSession
class FloorControllerTests {
    @Autowired MockMvc mvc;
    @Autowired JsonMapper json;
    @Autowired JdbcTemplate jdbc;
    @Autowired PlatformTransactionManager transactions;
    // Real repositories; the spies only let single tests simulate a second request at the right moment.
    @MockitoSpyBean RoomRepository rooms;
    @MockitoSpyBean DiningTableRepository tables;

    @AfterEach
    void cleanUp() {
        tables.deleteAll();
        rooms.deleteAll();
    }

    @Test
    void createsRoomWithLocationAndRejectsDuplicateNameIgnoringCase() throws Exception {
        var created = createRoom(new RoomRequest(" Terrasse ", "Draußen, nur im Sommer", true))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.name").value("Terrasse"))
                .andExpect(jsonPath("$.activeTables").value(0));
        var id = idOf(created);
        created.andExpect(header().string("Location", endsWith("/rooms/" + id)));

        mvc.perform(get("/rooms/{roomId}", id)).andExpect(status().isOk())
                .andExpect(jsonPath("$.description").value("Draußen, nur im Sommer"));

        createRoom(new RoomRequest("TERRASSE", null, true))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.detail").value("Es gibt schon einen Raum mit diesem Namen."));
        createRoom(new RoomRequest(" ", null, true)).andExpect(status().isBadRequest());
    }

    // Skips the service check, like two simultaneous requests that both passed it.
    @Test
    void databaseRejectsRoomNamesThatDifferOnlyInCase() {
        rooms.saveAndFlush(new Room("Saal", null));
        var bar = rooms.saveAndFlush(new Room("Bar", null));

        assertThatThrownBy(() -> rooms.saveAndFlush(new Room("saal", null)))
                .isInstanceOf(DataIntegrityViolationException.class);
        bar.update("SAAL", null);
        assertThatThrownBy(() -> rooms.saveAndFlush(bar)).isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void answersConflictWhenAnotherRequestTakesTheRoomNameFirst() throws Exception {
        roomId("Saal");
        // The other room was saved right after this check, so only the database notices the duplicate.
        doReturn(false).when(rooms).existsByNameIgnoreCase("saal");

        createRoom(new RoomRequest("saal", null, true))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.detail").value("Der Name oder die Bezeichnung wurde gerade schon vergeben."));
    }

    @Test
    void answersConflictWhenTheTableChangesDuringTheRequest() throws Exception {
        var hall = roomId("Saal");
        var table = tableId(hall, "T1", 4);
        var otherRequest = new TransactionTemplate(transactions);
        otherRequest.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        // Another request changes the table after this one has read it.
        doAnswer(invocation -> {
            var read = tables.findById(table);
            otherRequest.executeWithoutResult(status -> jdbc.update(
                    "update dining_tables set capacity = 6, version = version + 1 where id = ?", table));
            return read;
        }).when(tables).findByIdAndRoomId(table, hall);

        mvc.perform(delete("/rooms/{roomId}/tables/{tableId}", hall, table))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.detail").value(
                        "Der Eintrag wurde gerade von jemand anderem geändert. Bitte neu laden."));
        mvc.perform(get("/rooms/{roomId}/tables", hall))
                .andExpect(jsonPath("$[0].active").value(true))
                .andExpect(jsonPath("$[0].capacity").value(6));
    }

    @Test
    void acceptsValuesUpToTheLimitsAndRejectsLongerOnes() throws Exception {
        var hall = idOf(createRoom(new RoomRequest("n".repeat(80), "d".repeat(255), true))
                .andExpect(status().isCreated()));
        createRoom(new RoomRequest("n".repeat(81), null, true)).andExpect(status().isBadRequest());
        createRoom(new RoomRequest("Saal", "d".repeat(256), true)).andExpect(status().isBadRequest());

        createTable(hall, new TableRequest("t".repeat(20), 20, true)).andExpect(status().isCreated());
        createTable(hall, new TableRequest("T1", 1, true)).andExpect(status().isCreated());
        createTable(hall, new TableRequest("t".repeat(21), 2, true)).andExpect(status().isBadRequest());
    }

    @Test
    void createsTablesBelowTheirRoomWithUniqueLabelsPerRoom() throws Exception {
        var hall = roomId("Saal");
        var terrace = roomId("Terrasse");

        var created = createTable(hall, new TableRequest("T1", 4, true))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.roomId").value(hall.toString()))
                .andExpect(jsonPath("$.roomName").value("Saal"));
        created.andExpect(header().string("Location",
                endsWith("/rooms/" + hall + "/tables/" + idOf(created))));

        createTable(hall, new TableRequest("t1", 2, true))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.detail").value("In diesem Raum gibt es schon einen Tisch mit dieser Bezeichnung."));
        // The same label is fine in another room.
        createTable(terrace, new TableRequest("T1", 2, true)).andExpect(status().isCreated());

        createTable(hall, new TableRequest("T2", 0, true)).andExpect(status().isBadRequest());
        createTable(hall, new TableRequest("T2", 21, true)).andExpect(status().isBadRequest());
        createTable(hall, new TableRequest("", 2, true)).andExpect(status().isBadRequest());
        createTable(UUID.randomUUID(), new TableRequest("T9", 2, true)).andExpect(status().isNotFound());
    }

    @Test
    void listsTablesOfRoomSortedByLabelAndCountsActiveOnes() throws Exception {
        var hall = roomId("Saal");
        tableId(hall, "B2", 2);
        var retired = tableId(hall, "a1", 4);
        tableId(hall, "C3", 6);
        mvc.perform(delete("/rooms/{roomId}/tables/{tableId}", hall, retired)).andExpect(status().isNoContent());

        mvc.perform(get("/rooms/{roomId}/tables", hall))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(3))
                .andExpect(jsonPath("$[0].label").value("a1"))
                .andExpect(jsonPath("$[0].active").value(false))
                .andExpect(jsonPath("$[2].label").value("C3"));
        mvc.perform(get("/rooms/{roomId}", hall)).andExpect(jsonPath("$.activeTables").value(2));
    }

    @Test
    void searchesTablesByRoomMinimumCapacityAndStateWithPaging() throws Exception {
        var hall = roomId("Saal");
        var terrace = roomId("Terrasse");
        tableId(hall, "T3", 6);
        tableId(hall, "T1", 2);
        tableId(hall, "T2", 4);
        tableId(terrace, "A1", 8);

        mvc.perform(get("/tables").param("minCapacity", "4").param("size", "2"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.page.totalElements").value(3))
                .andExpect(jsonPath("$.page.totalPages").value(2))
                .andExpect(jsonPath("$.content[0].label").value("A1"))
                .andExpect(jsonPath("$.content[0].roomName").value("Terrasse"))
                .andExpect(jsonPath("$.content[1].label").value("T2"));

        mvc.perform(get("/tables").param("roomId", hall.toString()).param("minCapacity", "4")
                        .param("page", "0"))
                .andExpect(jsonPath("$.page.totalElements").value(2))
                .andExpect(jsonPath("$.content[0].label").value("T2"))
                .andExpect(jsonPath("$.content[1].label").value("T3"));

        mvc.perform(get("/tables").param("minCapacity", "0")).andExpect(status().isBadRequest());
    }

    @Test
    void rejectsRoomAndTableEditsWithAnOutdatedVersion() throws Exception {
        var hall = roomId("Saal");
        var table = tableId(hall, "T1", 4);
        var roomVersion = versionOf(mvc.perform(get("/rooms/{roomId}", hall)).andExpect(status().isOk()));
        var tableVersion = versionOf(
                mvc.perform(get("/rooms/{roomId}/tables/{tableId}", hall, table)).andExpect(status().isOk()));

        putRoom(hall, new RoomUpdateRequest(roomVersion, "Großer Saal", null, true))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.version").value(roomVersion + 1));
        putRoom(hall, new RoomUpdateRequest(roomVersion, "Alter Name", null, true))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.detail").value(
                        "Der Eintrag wurde gerade von jemand anderem geändert. Bitte neu laden."));
        mvc.perform(get("/rooms/{roomId}", hall))
                .andExpect(jsonPath("$.name").value("Großer Saal"))
                .andExpect(jsonPath("$.version").value(roomVersion + 1));

        putTable(hall, table, new TableUpdateRequest(tableVersion, "T2", 6, true))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.version").value(tableVersion + 1));
        putTable(hall, table, new TableUpdateRequest(tableVersion, "Alt", 4, true))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.detail").value(
                        "Der Eintrag wurde gerade von jemand anderem geändert. Bitte neu laden."));
        mvc.perform(get("/rooms/{roomId}/tables/{tableId}", hall, table))
                .andExpect(jsonPath("$.label").value("T2"))
                .andExpect(jsonPath("$.capacity").value(6));
    }

    @Test
    void requiresTheVersionWhenEditing() throws Exception {
        var hall = roomId("Saal");
        var table = tableId(hall, "T1", 4);

        mvc.perform(put("/rooms/{roomId}", hall).contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(new RoomRequest("Saal neu", null, true))))
                .andExpect(status().isBadRequest());
        mvc.perform(put("/rooms/{roomId}/tables/{tableId}", hall, table).contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(new TableRequest("T2", 4, true))))
                .andExpect(status().isBadRequest());
    }

    @Test
    void findsTablesOnlyThroughTheirOwnRoom() throws Exception {
        var hall = roomId("Saal");
        var terrace = roomId("Terrasse");
        var table = tableId(hall, "T1", 4);

        mvc.perform(get("/rooms/{roomId}/tables/{tableId}", hall, table)).andExpect(status().isOk());
        mvc.perform(get("/rooms/{roomId}/tables/{tableId}", terrace, table))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.detail").value("Der Tisch wurde nicht gefunden."));
    }

    @Test
    void retiresRoomOnlyWithoutActiveTablesAndKeepsRetiredRoomFree() throws Exception {
        var hall = roomId("Saal");
        var table = tableId(hall, "T1", 4);

        mvc.perform(delete("/rooms/{roomId}", hall))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.detail").value(
                        "Der Raum hat noch aktive Tische. Lege zuerst alle Tische des Raums still."));
        putRoom(hall, new RoomRequest("Saal", null, false)).andExpect(status().isConflict());

        mvc.perform(delete("/rooms/{roomId}/tables/{tableId}", hall, table)).andExpect(status().isNoContent());
        mvc.perform(delete("/rooms/{roomId}", hall)).andExpect(status().isNoContent());
        mvc.perform(get("/rooms").param("active", "false"))
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].active").value(false));

        // A retired room gets no new or reactivated tables, but the data stays.
        createTable(hall, new TableRequest("T2", 2, true))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.detail").value("Der Raum ist stillgelegt. Aktiviere zuerst den Raum."));
        putTable(hall, table, new TableRequest("T1", 4, true)).andExpect(status().isConflict());
        putTable(hall, table, new TableRequest("T1 neu", 6, false))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.label").value("T1 neu"));

        putRoom(hall, new RoomRequest("Saal", "wieder offen", true)).andExpect(status().isOk());
        putTable(hall, table, new TableRequest("T1", 4, true))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.active").value(true));
    }

    @Test
    void updatesRoomAndTableWithDuplicateChecks() throws Exception {
        var hall = roomId("Saal");
        roomId("Bar");
        var first = tableId(hall, "T1", 2);
        tableId(hall, "T2", 2);

        putRoom(hall, new RoomRequest("bar", null, true)).andExpect(status().isConflict());
        putRoom(hall, new RoomRequest("Großer Saal", "", true))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("Großer Saal"))
                .andExpect(jsonPath("$.description").doesNotExist());

        putTable(hall, first, new TableRequest("T2", 2, true)).andExpect(status().isConflict());
        putTable(hall, first, new TableRequest("T1", 8, true))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.capacity").value(8))
                .andExpect(jsonPath("$.roomName").value("Großer Saal"));
    }

    @Test
    void letsAllStaffReadButOnlyManagersChange() throws Exception {
        var hall = roomId("Saal");
        var table = tableId(hall, "T1", 4);
        var service = user("service@test.local").roles("SERVICE");

        mvc.perform(get("/rooms").with(service)).andExpect(status().isOk());
        mvc.perform(get("/rooms/{roomId}/tables", hall).with(service)).andExpect(status().isOk());
        mvc.perform(get("/tables").with(service)).andExpect(status().isOk());

        mvc.perform(post("/rooms").with(service).contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(new RoomRequest("Keller", null, true))))
                .andExpect(status().isForbidden());
        mvc.perform(delete("/rooms/{roomId}/tables/{tableId}", hall, table).with(service))
                .andExpect(status().isForbidden());
        mvc.perform(get("/rooms").with(anonymous())).andExpect(status().isUnauthorized());
    }

    private ResultActions createRoom(RoomRequest request) throws Exception {
        return mvc.perform(post("/rooms").contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(request)));
    }

    private ResultActions putRoom(UUID roomId, RoomRequest request) throws Exception {
        var version = versionOf(mvc.perform(get("/rooms/{roomId}", roomId)).andExpect(status().isOk()));
        return putRoom(roomId, new RoomUpdateRequest(version, request.name(), request.description(), request.active()));
    }

    private ResultActions putRoom(UUID roomId, RoomUpdateRequest request) throws Exception {
        return mvc.perform(put("/rooms/{roomId}", roomId).contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(request)));
    }

    private ResultActions createTable(UUID roomId, TableRequest request) throws Exception {
        return mvc.perform(post("/rooms/{roomId}/tables", roomId).contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(request)));
    }

    private ResultActions putTable(UUID roomId, UUID tableId, TableRequest request) throws Exception {
        var version = versionOf(mvc.perform(get("/rooms/{roomId}/tables/{tableId}", roomId, tableId))
                .andExpect(status().isOk()));
        return putTable(roomId, tableId,
                new TableUpdateRequest(version, request.label(), request.capacity(), request.active()));
    }

    private ResultActions putTable(UUID roomId, UUID tableId, TableUpdateRequest request) throws Exception {
        return mvc.perform(put("/rooms/{roomId}/tables/{tableId}", roomId, tableId)
                .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(request)));
    }

    private UUID roomId(String name) throws Exception {
        return idOf(createRoom(new RoomRequest(name, null, true)).andExpect(status().isCreated()));
    }

    private UUID tableId(UUID roomId, String label, int capacity) throws Exception {
        return idOf(createTable(roomId, new TableRequest(label, capacity, true)).andExpect(status().isCreated()));
    }

    private UUID idOf(ResultActions result) throws Exception {
        var body = result.andReturn().getResponse().getContentAsString();
        return UUID.fromString(json.readTree(body).get("id").asString());
    }

    private long versionOf(ResultActions result) throws Exception {
        var body = result.andReturn().getResponse().getContentAsString();
        return json.readTree(body).get("version").asLong();
    }
}
