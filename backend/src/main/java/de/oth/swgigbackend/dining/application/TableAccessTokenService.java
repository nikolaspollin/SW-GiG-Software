package de.oth.swgigbackend.dining.application;

import de.oth.swgigbackend.dining.api.AccessTokenResponse;
import de.oth.swgigbackend.dining.domain.DiningSession;
import de.oth.swgigbackend.dining.domain.DiningSession.Status;
import de.oth.swgigbackend.dining.domain.TableAccessToken;
import de.oth.swgigbackend.dining.domain.TableAccessToken.State;
import de.oth.swgigbackend.dining.persistence.DiningSessionRepository;
import de.oth.swgigbackend.dining.persistence.TableAccessTokenRepository;
import de.oth.swgigbackend.floor.persistence.DiningTableRepository;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.security.SecureRandom;
import java.time.Instant;
import java.util.Base64;
import java.util.UUID;

/** Issues, rotates, revokes and searches the QR access tokens; every dining session gets its own code. */
@Service
public class TableAccessTokenService {
    private static final int QR_SIZE = 320;

    private final TableAccessTokenRepository tokenRepository;
    private final DiningSessionRepository sessionRepository;
    private final DiningTableRepository tableRepository;
    private final QrCodeRenderer qrCodeRenderer;
    private final String guestUrl;
    private final SecureRandom random = new SecureRandom();

    public TableAccessTokenService(TableAccessTokenRepository tokenRepository,
                                   DiningSessionRepository sessionRepository, DiningTableRepository tableRepository,
                                   QrCodeRenderer qrCodeRenderer,
                                   @Value("${gig.guest-url:http://localhost:4200/menu}") String guestUrl) {
        this.tokenRepository = tokenRepository;
        this.sessionRepository = sessionRepository;
        this.tableRepository = tableRepository;
        this.qrCodeRenderer = qrCodeRenderer;
        this.guestUrl = guestUrl;
    }

    @Transactional(readOnly = true)
    public AccessTokenResponse getToken(UUID id) {
        return toResponse(requireToken(id));
    }

    @Transactional(readOnly = true)
    public Page<AccessTokenResponse> search(UUID roomId, UUID tableId, UUID sessionId, Boolean active,
                                            Pageable pageable) {
        return tokenRepository.search(roomId, tableId, sessionId, active, Status.OPEN, pageable)
                .map(this::toResponse);
    }

    /** Gives a newly opened session its first QR code; the session feature calls this in its own transaction. */
    @Transactional
    public void issueFirst(DiningSession session) {
        tokenRepository.save(newToken(session));
    }

    /** The code the service staff shows the guests of an open session. */
    @Transactional(readOnly = true)
    public AccessTokenResponse currentForSession(UUID sessionId) {
        var session = sessionRepository.findById(sessionId).orElseThrow(SessionNotFoundException::new);
        if (!session.isOpen())
            throw new SessionEndedException();
        return tokenRepository.findBySessionIdAndRevokedAtIsNull(sessionId).stream().findFirst()
                .map(this::toResponse).orElseThrow(NoActiveAccessTokenException::new);
    }

    // A new code replaces one that was photographed or revoked by mistake; older codes of the visit stop at once.
    @Transactional
    public AccessTokenResponse issueNew(UUID sessionId) {
        var session = sessionRepository.findWithTableById(sessionId).orElseThrow(SessionNotFoundException::new);
        // The table lock serializes two staff members renewing the code of the same visit.
        tableRepository.findByIdForUpdate(session.getTable().getId());
        if (!session.isOpen())
            throw new SessionEndedException();
        var now = Instant.now();
        tokenRepository.findBySessionIdAndRevokedAtIsNull(sessionId).forEach(token -> token.revoke(now));
        return toResponse(tokenRepository.save(newToken(session)));
    }

    @Transactional
    public AccessTokenResponse rotate(UUID id) {
        return issueNew(requireToken(id).getSession().getId());
    }

    // Revoking twice changes nothing, so a repeated request after a lost response is harmless.
    @Transactional
    public void revoke(UUID id) {
        var token = requireToken(id);
        if (token.getRevokedAt() == null)
            token.revoke(Instant.now());
    }

    @Transactional(readOnly = true)
    public byte[] qrCode(UUID id) {
        var token = requireToken(id);
        if (token.getState() != State.ACTIVE)
            throw new AccessTokenNotActiveException();
        return qrCodeRenderer.png(AccessTokenResponse.guestLink(guestUrl, token.getValue()), QR_SIZE);
    }

    private TableAccessToken newToken(DiningSession session) {
        // 32 random bytes cannot be guessed; URL-safe Base64 keeps the link short enough for a QR code.
        var bytes = new byte[32];
        random.nextBytes(bytes);
        var value = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
        return new TableAccessToken(session, value, Instant.now());
    }

    private TableAccessToken requireToken(UUID id) {
        return tokenRepository.findWithSessionById(id).orElseThrow(AccessTokenNotFoundException::new);
    }

    private AccessTokenResponse toResponse(TableAccessToken token) {
        return AccessTokenResponse.from(token, guestUrl);
    }
}
