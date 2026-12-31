package de.oth.swgigbackend.dining.api;

import de.oth.swgigbackend.dining.persistence.DiningSessionRepository;
import de.oth.swgigbackend.dining.persistence.TableAccessTokenRepository;
import de.oth.swgigbackend.floor.api.RoomRequest;
import de.oth.swgigbackend.floor.api.TableRequest;
import de.oth.swgigbackend.floor.api.TableUpdateRequest;
import de.oth.swgigbackend.floor.persistence.DiningTableRepository;
import de.oth.swgigbackend.floor.persistence.RoomRepository;
import de.oth.swgigbackend.security.WithManagerSession;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import tools.jackson.databind.json.JsonMapper;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.endsWith;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.anonymous;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

// HTTP integration tests for dining sessions: opening rules, guest count, ending, search and permissions.
@SpringBootTest(properties = "spring.datasource.url=jdbc:h2:mem:dining-session-tests;DB_CLOSE_DELAY=-1")
@AutoConfigureMockMvc
@WithManagerSession
class DiningSessionControllerTests {
    @Autowired MockMvc mvc;
    @Autowired JsonMapper json;
    @Autowired DiningSessionRepository sessions;
    @Autowired TableAccessTokenRepository tokens;
    @Autowired DiningTableRepository tables;
    @Autowired RoomRepository rooms;

    @AfterEach
    void cleanUp() {
        tokens.deleteAll();
        sessions.deleteAll();
        tables.deleteAll();
        rooms.deleteAll();
    }

    @Test
    void opensSessionOnFreeActiveTableWithLocation() throws Exception {
        var hall = roomId("Saal");
        var table = tableId(hall, "T1", 4);

        var opened = open(table, 3)
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.tableLabel").value("T1"))
                .andExpect(jsonPath("$.roomName").value("Saal"))
                .andExpect(jsonPath("$.guestCount").value(3))
                .andExpect(jsonPath("$.status").value("OPEN"))
                .andExpect(jsonPath("$.openedAt").exists())
                .andExpect(jsonPath("$.endedAt").doesNotExist());
        var id = idOf(opened);
        opened.andExpect(header().string("Location", endsWith("/dining-sessions/" + id)));

        mvc.perform(get("/dining-sessions/{id}", id)).andExpect(status().isOk())
                .andExpect(jsonPath("$.tableId").value(table.toString()));
    }

    @Test
    void rejectsSecondSessionRetiredTableAndInvalidGuestCounts() throws Exception {
        var hall = roomId("Saal");
        var table = tableId(hall, "T1", 4);
        var retired = tableId(hall, "T2", 4);
        mvc.perform(delete("/rooms/{roomId}/tables/{tableId}", hall, retired)).andExpect(status().isNoContent());

        open(table, 2).andExpect(status().isCreated());
        open(table, 2)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.detail").value("Am Tisch läuft schon eine Sitzung."));
        open(retired, 2)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.detail").value("Der Tisch ist stillgelegt. Dort können keine Gäste platziert werden."));

        var other = tableId(hall, "T3", 4);
        open(other, 5)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value("Der Tisch hat nur 4 Plätze."));
        open(other, 0).andExpect(status().isBadRequest());
        open(UUID.randomUUID(), 2).andExpect(status().isNotFound());
    }

    @Test
    void twoSimultaneousOpeningsGiveOneSessionAndOneConflict() throws Exception {
        var table = tableId(roomId("Saal"), "T1", 4);
        var start = new CountDownLatch(1);
        Callable<Integer> openAtOnce = () -> {
            start.await();
            // Each thread signs in on its own, the test user only lives in the test thread.
            return mvc.perform(post("/dining-sessions").with(user("service@test.local").roles("SERVICE"))
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(json.writeValueAsString(new SessionOpenRequest(table, 2))))
                    .andReturn().getResponse().getStatus();
        };
        try (var executor = Executors.newFixedThreadPool(2)) {
            var first = executor.submit(openAtOnce);
            var second = executor.submit(openAtOnce);
            start.countDown();
            assertThat(List.of(first.get(), second.get())).containsExactlyInAnyOrder(201, 409);
        }
        assertThat(sessions.count()).isEqualTo(1);
    }

    @Test
    void changesGuestCountOnlyWhileOpenAndWithinSeats() throws Exception {
        var table = tableId(roomId("Saal"), "T1", 4);
        var id = idOf(open(table, 2));

        update(id, 4).andExpect(status().isOk()).andExpect(jsonPath("$.guestCount").value(4));
        update(id, 6).andExpect(status().isBadRequest());

        end(id, "CLOSED").andExpect(status().isOk());
        update(id, 3)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.detail").value("Die Sitzung ist schon beendet."));
    }

    @Test
    void rejectsGuestCountChangesWithAnOutdatedOrMissingVersion() throws Exception {
        var id = idOf(open(tableId(roomId("Saal"), "T1", 4), 2));
        var version = versionOf(id);

        update(id, version, 3)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.version").value(version + 1));
        update(id, version, 4)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.detail").value(
                        "Die Sitzung wurde gerade von jemand anderem geändert. Bitte neu laden."));
        mvc.perform(get("/dining-sessions/{id}", id)).andExpect(jsonPath("$.guestCount").value(3));

        mvc.perform(put("/dining-sessions/{id}", id).contentType(MediaType.APPLICATION_JSON)
                .content("{\"guestCount\":4}")).andExpect(status().isBadRequest());
    }

    @Test
    void closesOrCancelsSessionOnceAndFreesTheTable() throws Exception {
        var table = tableId(roomId("Saal"), "T1", 4);
        var first = idOf(open(table, 2));

        end(first, "OPEN")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value("Eine Sitzung kann nur geschlossen oder storniert werden."));
        end(first, "CLOSED")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("CLOSED"))
                .andExpect(jsonPath("$.endedAt").exists());
        end(first, "CANCELLED").andExpect(status().isConflict());

        // The table is free again for the next guests.
        var second = idOf(open(table, 4).andExpect(status().isCreated()));
        end(second, "CANCELLED").andExpect(status().isOk()).andExpect(jsonPath("$.status").value("CANCELLED"));
    }

    @Test
    void tableWithOpenSessionCannotBeRetired() throws Exception {
        var hall = roomId("Saal");
        var table = tableId(hall, "T1", 4);
        var session = idOf(open(table, 2));

        mvc.perform(delete("/rooms/{roomId}/tables/{tableId}", hall, table))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.detail").value("Der Tisch hat eine offene Sitzung und kann nicht stillgelegt werden."));
        putTable(hall, table, new TableRequest("T1", 4, false))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.detail").value("Der Tisch hat eine offene Sitzung und kann nicht stillgelegt werden."));

        end(session, "CLOSED").andExpect(status().isOk());
        mvc.perform(delete("/rooms/{roomId}/tables/{tableId}", hall, table)).andExpect(status().isNoContent());
    }

    @Test
    void tableKeepsAtLeastAsManySeatsAsGuestsSitThere() throws Exception {
        var hall = roomId("Saal");
        var table = tableId(hall, "T1", 6);
        var session = idOf(open(table, 4));

        putTable(hall, table, new TableRequest("T1", 3, true))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.detail").value("Am Tisch sitzen gerade 4 Gäste. Er braucht mindestens so viele Plätze."));
        putTable(hall, table, new TableRequest("T1", 4, true)).andExpect(status().isOk());
        update(session, 5).andExpect(status().isBadRequest());

        // A free table can get fewer seats again.
        end(session, "CLOSED").andExpect(status().isOk());
        putTable(hall, table, new TableRequest("T1", 2, true)).andExpect(status().isOk());
    }

    @Test
    void seatingGuestsWhileTheirTableIsEditedNeverDeadlocks() throws Exception {
        var hall = roomId("Saal");
        // Several rounds, because the two requests do not overlap in the same way every time.
        for (int round = 0; round < 10; round++) {
            var table = tableId(hall, "T" + round, 4);
            var start = new CountDownLatch(1);
            Callable<Integer> seatGuests = () -> {
                start.await();
                return mvc.perform(post("/dining-sessions").with(user("service@test.local").roles("SERVICE"))
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(json.writeValueAsString(new SessionOpenRequest(table, 4))))
                        .andReturn().getResponse().getStatus();
            };
            var fewerSeats = new TableUpdateRequest(0L, "T" + round, 2, true);
            Callable<Integer> removeSeats = () -> {
                start.await();
                return mvc.perform(put("/rooms/{roomId}/tables/{tableId}", hall, table)
                                .with(user("manager@test.local").roles("MANAGER"))
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(json.writeValueAsString(fewerSeats)))
                        .andReturn().getResponse().getStatus();
            };
            try (var executor = Executors.newFixedThreadPool(2)) {
                var seated = executor.submit(seatGuests);
                var edited = executor.submit(removeSeats);
                start.countDown();
                // Whoever comes first wins, the other one gets a readable error.
                assertThat(List.of(seated.get(), edited.get())).isIn(List.of(201, 409), List.of(400, 200));
            }
        }
    }

    @Test
    void searchesSessionsByRoomTableStatusAndDateNewestFirst() throws Exception {
        var hall = roomId("Saal");
        var terrace = roomId("Terrasse");
        var t1 = tableId(hall, "T1", 4);
        var t2 = tableId(hall, "T2", 4);
        var a1 = tableId(terrace, "A1", 4);
        end(idOf(open(t1, 2)), "CLOSED");
        open(t1, 3);
        open(t2, 4);
        open(a1, 1);

        mvc.perform(get("/dining-sessions").param("roomId", hall.toString()).param("size", "2"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.page.totalElements").value(3))
                .andExpect(jsonPath("$.page.totalPages").value(2))
                .andExpect(jsonPath("$.content[0].tableLabel").value("T2"))
                .andExpect(jsonPath("$.content[1].guestCount").value(3));

        mvc.perform(get("/dining-sessions").param("tableId", t1.toString()).param("status", "CLOSED"))
                .andExpect(jsonPath("$.page.totalElements").value(1))
                .andExpect(jsonPath("$.content[0].guestCount").value(2));

        mvc.perform(get("/dining-sessions").param("date", LocalDate.now().toString()))
                .andExpect(jsonPath("$.page.totalElements").value(4));
        mvc.perform(get("/dining-sessions").param("date", LocalDate.now().minusDays(1).toString()))
                .andExpect(jsonPath("$.page.totalElements").value(0));
        mvc.perform(get("/dining-sessions").param("status", "UNKNOWN")).andExpect(status().isBadRequest());
    }

    @Test
    void letsServiceAndManagersWorkWithSessionsButNoOneElse() throws Exception {
        var table = tableId(roomId("Saal"), "T1", 4);
        var service = user("service@test.local").roles("SERVICE");
        var kitchen = user("kitchen@test.local").roles("KITCHEN");

        mvc.perform(post("/dining-sessions").with(service).contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(new SessionOpenRequest(table, 2))))
                .andExpect(status().isCreated());
        mvc.perform(get("/dining-sessions").with(service)).andExpect(status().isOk());
        mvc.perform(get("/dining-sessions").with(kitchen)).andExpect(status().isForbidden());
        mvc.perform(get("/dining-sessions").with(anonymous())).andExpect(status().isUnauthorized());
        // A guest's table token is no staff login.
        mvc.perform(get("/dining-sessions").with(anonymous()).header("Authorization", "Bearer any-guest-token"))
                .andExpect(status().isUnauthorized());
    }

    private ResultActions open(UUID tableId, int guests) throws Exception {
        return mvc.perform(post("/dining-sessions").contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(new SessionOpenRequest(tableId, guests))));
    }

    private ResultActions update(UUID id, int guests) throws Exception {
        return update(id, versionOf(id), guests);
    }

    private long versionOf(UUID id) throws Exception {
        var body = mvc.perform(get("/dining-sessions/{id}", id)).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        return json.readTree(body).get("version").asLong();
    }

    private ResultActions update(UUID id, long version, int guests) throws Exception {
        return mvc.perform(put("/dining-sessions/{id}", id).contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(new SessionUpdateRequest(version, guests))));
    }

    private ResultActions end(UUID id, String status) throws Exception {
        return mvc.perform(put("/dining-sessions/{id}/status", id).contentType(MediaType.APPLICATION_JSON)
                .content("{\"status\":\"" + status + "\"}"));
    }

    private ResultActions putTable(UUID roomId, UUID tableId, TableRequest request) throws Exception {
        // Edits need the version the editor saw last.
        var current = mvc.perform(get("/rooms/{roomId}/tables/{tableId}", roomId, tableId))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        var update = new TableUpdateRequest(json.readTree(current).get("version").asLong(),
                request.label(), request.capacity(), request.active());
        return mvc.perform(put("/rooms/{roomId}/tables/{tableId}", roomId, tableId)
                .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(update)));
    }

    private UUID roomId(String name) throws Exception {
        var result = mvc.perform(post("/rooms").contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(new RoomRequest(name, null, true))));
        return idOf(result.andExpect(status().isCreated()));
    }

    private UUID tableId(UUID roomId, String label, int capacity) throws Exception {
        var result = mvc.perform(post("/rooms/{roomId}/tables", roomId).contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(new TableRequest(label, capacity, true))));
        return idOf(result.andExpect(status().isCreated()));
    }

    private UUID idOf(ResultActions result) throws Exception {
        var body = result.andReturn().getResponse().getContentAsString();
        return UUID.fromString(json.readTree(body).get("id").asString());
    }
}
