package de.oth.swgigbackend.dining.application;

import de.oth.swgigbackend.dining.domain.TableAccessToken.State;
import de.oth.swgigbackend.dining.persistence.TableAccessTokenRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

/** Checks the QR token a guest sends and finds the dining session it belongs to. */
@Service
public class GuestTableAccess {
    private final TableAccessTokenRepository tokenRepository;

    public GuestTableAccess(TableAccessTokenRepository tokenRepository) {
        this.tokenRepository = tokenRepository;
    }

    /** The guest's table and open session; guest features such as cart and orders call this on every request. */
    public record GuestTable(UUID sessionId, UUID tableId, String tableLabel, String roomName) {}

    /** Resolves a guest token, or fails with 401 if it is unknown, revoked or its visit has ended. */
    @Transactional(readOnly = true)
    public GuestTable requireOpenSession(String tokenValue) {
        var token = tokenRepository.findByValue(tokenValue).orElseThrow(InvalidGuestAccessException::new);
        if (token.getState() != State.ACTIVE)
            throw new InvalidGuestAccessException();
        var table = token.getTable();
        return new GuestTable(token.getSession().getId(), table.getId(), table.getLabel(), table.getRoom().getName());
    }
}
