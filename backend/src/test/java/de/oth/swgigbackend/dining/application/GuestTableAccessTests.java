package de.oth.swgigbackend.dining.application;

import de.oth.swgigbackend.dining.api.SessionOpenRequest;
import de.oth.swgigbackend.dining.domain.DiningSession.Status;
import de.oth.swgigbackend.dining.persistence.DiningSessionRepository;
import de.oth.swgigbackend.dining.persistence.TableAccessTokenRepository;
import de.oth.swgigbackend.floor.domain.DiningTable;
import de.oth.swgigbackend.floor.domain.Room;
import de.oth.swgigbackend.floor.persistence.DiningTableRepository;
import de.oth.swgigbackend.floor.persistence.RoomRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

// Checks how a guest's QR token leads to the dining session it was issued for, and every way it is refused.
@SpringBootTest(properties = "spring.datasource.url=jdbc:h2:mem:guest-access-tests;DB_CLOSE_DELAY=-1")
class GuestTableAccessTests {
    private static final String REFUSED = "Der QR-Code gilt nicht mehr. Bitte wende dich an den Service.";

    @Autowired GuestTableAccess guestAccess;
    @Autowired DiningSessionService sessionService;
    @Autowired TableAccessTokenService tokenService;
    @Autowired TableAccessTokenRepository tokens;
    @Autowired DiningSessionRepository sessions;
    @Autowired DiningTableRepository tables;
    @Autowired RoomRepository rooms;

    DiningTable table;

    @BeforeEach
    void createTable() {
        var room = rooms.save(new Room("Terrasse", null));
        table = tables.save(new DiningTable(room, "A1", 4));
    }

    @AfterEach
    void cleanUp() {
        tokens.deleteAll();
        sessions.deleteAll();
        tables.deleteAll();
        rooms.deleteAll();
    }

    @Test
    void codeOfAnOpenSessionLeadsToThatSession() {
        var session = open();

        var guest = guestAccess.requireOpenSession(currentValue(session));

        assertThat(guest.sessionId()).isEqualTo(session);
        assertThat(guest.tableId()).isEqualTo(table.getId());
        assertThat(guest.tableLabel()).isEqualTo("A1");
        assertThat(guest.roomName()).isEqualTo("Terrasse");
    }

    @Test
    void photographedCodeOfAnEarlierVisitCannotOrderForTheNextGuests() {
        var first = open();
        var oldValue = currentValue(first);
        sessionService.end(first, Status.CLOSED);
        var second = open();

        assertRefused(oldValue);
        assertThat(guestAccess.requireOpenSession(currentValue(second)).sessionId()).isEqualTo(second);
    }

    @Test
    void unknownRevokedAndReplacedCodesAreRefused() {
        var session = open();
        assertRefused("unknown");

        var replaced = currentValue(session);
        tokenService.issueNew(session);
        assertRefused(replaced);

        var revoked = tokenService.currentForSession(session);
        tokenService.revoke(revoked.id());
        assertRefused(tokens.findById(revoked.id()).orElseThrow().getValue());
    }

    @Test
    void cancelledVisitMakesItsCodeUseless() {
        var session = open();
        var value = currentValue(session);
        sessionService.end(session, Status.CANCELLED);

        assertRefused(value);
    }

    private UUID open() {
        return sessionService.open(new SessionOpenRequest(table.getId(), 2)).id();
    }

    private String currentValue(UUID sessionId) {
        var id = tokenService.currentForSession(sessionId).id();
        return tokens.findById(id).orElseThrow().getValue();
    }

    private void assertRefused(String value) {
        assertThatThrownBy(() -> guestAccess.requireOpenSession(value))
                .isInstanceOfSatisfying(ResponseStatusException.class, exception -> {
                    assertThat(exception.getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
                    assertThat(exception.getReason()).isEqualTo(REFUSED);
                });
    }
}
