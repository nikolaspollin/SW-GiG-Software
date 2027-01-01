package de.oth.swgigbackend.dining.api;

import de.oth.swgigbackend.dining.persistence.DiningSessionRepository;
import de.oth.swgigbackend.dining.persistence.TableAccessTokenRepository;
import de.oth.swgigbackend.floor.api.RoomRequest;
import de.oth.swgigbackend.floor.api.TableRequest;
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

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.endsWith;
import static org.hamcrest.Matchers.matchesPattern;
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

// HTTP integration tests for the QR codes of dining sessions: issuing, renewing, revoking, expiry, QR image and search.
@SpringBootTest(properties = "spring.datasource.url=jdbc:h2:mem:access-token-tests;DB_CLOSE_DELAY=-1")
@AutoConfigureMockMvc
@WithManagerSession
class TableAccessTokenControllerTests {
    @Autowired MockMvc mvc;
    @Autowired JsonMapper json;
    @Autowired TableAccessTokenRepository tokens;
    @Autowired DiningSessionRepository sessions;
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
    void openingASessionIssuesItsOwnCodeWithGuestLink() throws Exception {
        var table = tableId(roomId("Saal"), "T1");
        var session = openSession(table);

        current(session)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.sessionId").value(session.toString()))
                .andExpect(jsonPath("$.tableLabel").value("T1"))
                .andExpect(jsonPath("$.roomName").value("Saal"))
                .andExpect(jsonPath("$.state").value("ACTIVE"))
                // 32 random bytes as URL-safe Base64 give 43 characters.
                .andExpect(jsonPath("$.link").value(matchesPattern("http://localhost:4200/menu#access=[A-Za-z0-9_-]{43}")));
        current(UUID.randomUUID()).andExpect(status().isNotFound());
    }

    @Test
    void everyVisitGetsADifferentCodeAndTheOldOneExpires() throws Exception {
        var table = tableId(roomId("Saal"), "T1");
        var first = openSession(table);
        var firstToken = idOf(current(first));
        end(first);

        mvc.perform(get("/access-tokens/{id}", firstToken))
                .andExpect(jsonPath("$.state").value("EXPIRED"))
                .andExpect(jsonPath("$.link").doesNotExist());
        current(first).andExpect(status().isConflict());

        var second = openSession(table);
        var secondToken = idOf(current(second));
        assertThat(value(secondToken)).isNotEqualTo(value(firstToken));
    }

    @Test
    void newCodeForASessionRevokesTheOldOne() throws Exception {
        var session = openSession(tableId(roomId("Saal"), "T1"));
        var old = idOf(current(session));

        var renewed = mvc.perform(post("/dining-sessions/{id}/access-tokens", session))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.state").value("ACTIVE"));
        var renewedId = idOf(renewed);
        renewed.andExpect(header().string("Location", endsWith("/access-tokens/" + renewedId)));
        mvc.perform(get("/access-tokens/{id}", old)).andExpect(jsonPath("$.state").value("REVOKED"));
        current(session).andExpect(jsonPath("$.id").value(renewedId.toString()));

        // Managers rotate from the code list; that works the same way.
        var rotated = idOf(mvc.perform(post("/access-tokens/{id}/rotation", renewedId)).andExpect(status().isCreated()));
        mvc.perform(get("/access-tokens/{id}", renewedId)).andExpect(jsonPath("$.state").value("REVOKED"));

        end(session);
        mvc.perform(post("/access-tokens/{id}/rotation", rotated))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.detail").value("Die Sitzung ist schon beendet."));
    }

    @Test
    void revokesCodeRepeatablyUntilTheServiceIssuesANewOne() throws Exception {
        var session = openSession(tableId(roomId("Saal"), "T1"));
        var id = idOf(current(session));

        mvc.perform(delete("/access-tokens/{id}", id)).andExpect(status().isNoContent());
        mvc.perform(delete("/access-tokens/{id}", id)).andExpect(status().isNoContent());
        mvc.perform(get("/access-tokens/{id}/qr", id)).andExpect(status().isConflict());
        current(session)
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.detail").value("Die Sitzung hat gerade keinen gültigen QR-Code. Erzeuge einen neuen."));

        mvc.perform(post("/dining-sessions/{id}/access-tokens", session)).andExpect(status().isCreated());
        mvc.perform(delete("/access-tokens/{id}", UUID.randomUUID())).andExpect(status().isNotFound());
    }

    @Test
    void rendersQrCodeAsUncachedPng() throws Exception {
        var id = idOf(current(openSession(tableId(roomId("Saal"), "T1"))));

        var png = mvc.perform(get("/access-tokens/{id}/qr", id))
                .andExpect(status().isOk())
                .andExpect(content().contentType(MediaType.IMAGE_PNG))
                .andExpect(header().string("Cache-Control", "no-store"))
                .andReturn().getResponse().getContentAsByteArray();
        // Every PNG file starts with these bytes.
        assertThat(png).startsWith(0x89, 'P', 'N', 'G');
    }

    @Test
    void searchesCodesByRoomTableSessionAndValidityNewestFirst() throws Exception {
        var hall = roomId("Saal");
        var terrace = roomId("Terrasse");
        var t1 = tableId(hall, "T1");
        var t2 = tableId(hall, "T2");
        var a1 = tableId(terrace, "A1");
        var ended = openSession(t1);
        end(ended);
        var s1 = openSession(t1);
        openSession(t2);
        openSession(a1);

        mvc.perform(get("/access-tokens").param("roomId", hall.toString()).param("size", "2"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.page.totalElements").value(3))
                .andExpect(jsonPath("$.page.totalPages").value(2))
                .andExpect(jsonPath("$.content[0].tableLabel").value("T2"));
        mvc.perform(get("/access-tokens").param("tableId", t1.toString()).param("active", "true"))
                .andExpect(jsonPath("$.page.totalElements").value(1))
                .andExpect(jsonPath("$.content[0].sessionId").value(s1.toString()));
        mvc.perform(get("/access-tokens").param("active", "false"))
                .andExpect(jsonPath("$.page.totalElements").value(1))
                .andExpect(jsonPath("$.content[0].state").value("EXPIRED"));
        mvc.perform(get("/access-tokens").param("sessionId", ended.toString()))
                .andExpect(jsonPath("$.page.totalElements").value(1));
    }

    @Test
    void serviceShowsAndRenewsCodesButOnlyManagersManageTheList() throws Exception {
        var session = openSession(tableId(roomId("Saal"), "T1"));
        var id = idOf(current(session));
        var service = user("service@test.local").roles("SERVICE");
        var kitchen = user("kitchen@test.local").roles("KITCHEN");

        mvc.perform(get("/dining-sessions/{id}/access-token", session).with(service)).andExpect(status().isOk());
        mvc.perform(get("/access-tokens/{id}/qr", id).with(service)).andExpect(status().isOk());
        mvc.perform(post("/dining-sessions/{id}/access-tokens", session).with(service)).andExpect(status().isCreated());
        mvc.perform(get("/access-tokens").with(service)).andExpect(status().isForbidden());
        mvc.perform(delete("/access-tokens/{id}", id).with(service)).andExpect(status().isForbidden());
        mvc.perform(get("/access-tokens/{id}/qr", id).with(kitchen)).andExpect(status().isForbidden());
        mvc.perform(get("/access-tokens").with(anonymous())).andExpect(status().isUnauthorized());

        // The guest's own token opens no staff function either.
        var value = value(idOf(current(session)));
        mvc.perform(get("/dining-sessions").with(anonymous()).header("Authorization", "Bearer " + value))
                .andExpect(status().isUnauthorized());
        mvc.perform(get("/rooms").with(anonymous()).header("Authorization", "Bearer " + value))
                .andExpect(status().isUnauthorized());
    }

    private ResultActions current(UUID sessionId) throws Exception {
        return mvc.perform(get("/dining-sessions/{id}/access-token", sessionId));
    }

    private UUID openSession(UUID tableId) throws Exception {
        var result = mvc.perform(post("/dining-sessions").contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(new SessionOpenRequest(tableId, 2))));
        return idOf(result.andExpect(status().isCreated()));
    }

    private void end(UUID sessionId) throws Exception {
        mvc.perform(put("/dining-sessions/{id}/status", sessionId).contentType(MediaType.APPLICATION_JSON)
                .content("{\"status\":\"CLOSED\"}")).andExpect(status().isOk());
    }

    private String value(UUID tokenId) {
        return tokens.findById(tokenId).orElseThrow().getValue();
    }

    private UUID roomId(String name) throws Exception {
        var result = mvc.perform(post("/rooms").contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(new RoomRequest(name, null, true))));
        return idOf(result.andExpect(status().isCreated()));
    }

    private UUID tableId(UUID roomId, String label) throws Exception {
        var result = mvc.perform(post("/rooms/{roomId}/tables", roomId).contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(new TableRequest(label, 4, true))));
        return idOf(result.andExpect(status().isCreated()));
    }

    private UUID idOf(ResultActions result) throws Exception {
        var body = result.andReturn().getResponse().getContentAsString();
        return UUID.fromString(json.readTree(body).get("id").asString());
    }
}
