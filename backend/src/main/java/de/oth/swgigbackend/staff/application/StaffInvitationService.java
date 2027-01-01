package de.oth.swgigbackend.staff.application;

import de.oth.swgigbackend.staff.api.InvitationResponse;
import de.oth.swgigbackend.staff.domain.Staff;
import de.oth.swgigbackend.staff.domain.StaffInvitation;
import de.oth.swgigbackend.staff.persistence.StaffInvitationRepository;
import de.oth.swgigbackend.staff.persistence.StaffRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.HexFormat;
import java.util.UUID;

/** Issues, renews and accepts the invitations that let new staff choose their own password. */
@Service
public class StaffInvitationService {
    static final Duration VALID_FOR = Duration.ofHours(48);

    private final StaffInvitationRepository invitationRepository;
    private final StaffRepository staffRepository;
    private final StaffPasswords passwords;
    private final SecureRandom random = new SecureRandom();

    public StaffInvitationService(StaffInvitationRepository invitationRepository, StaffRepository staffRepository,
                                  StaffPasswords passwords) {
        this.invitationRepository = invitationRepository;
        this.staffRepository = staffRepository;
        this.passwords = passwords;
    }

    /** Creates the first invitation of a new staff member in the transaction that creates the account. */
    @Transactional
    public IssuedInvitation issueFirst(Staff staff) {
        return issueLink(invitationRepository.save(new StaffInvitation(staff)));
    }

    @Transactional
    public IssuedInvitation renew(UUID staffId) {
        // Locked before the person is read, so an email address that is being corrected right now is the new one.
        var current = invitationRepository.findByStaffIdForUpdate(staffId);
        var staff = staffRepository.findById(staffId).orElseThrow(StaffNotFoundException::new);
        // Accounts without an invitation, such as the demo accounts, have a password from the start.
        var invitation = current.filter(StaffInvitation::isOpen).orElseThrow(InvitationAlreadyAcceptedException::new);
        if (!staff.isActive())
            throw new InactiveStaffException();
        return issueLink(invitation);
    }

    // A link sent to a mistyped address must not work any more once the address is corrected.
    @Transactional
    public void withdrawLink(UUID staffId) {
        invitationRepository.findByStaffIdForUpdate(staffId).filter(StaffInvitation::isOpen)
                .ifPresent(StaffInvitation::withdrawLink);
    }

    @Transactional
    public void markSent(IssuedInvitation issued) {
        // The link may have been replaced or used while the email was on its way.
        invitationRepository.findByTokenHashForUpdate(hash(issued.token()))
                .ifPresent(invitation -> invitation.markSent(Instant.now()));
    }

    @Transactional(readOnly = true)
    public InvitationResponse find(String token) {
        var invitation = invitationRepository.findByTokenHash(hash(token))
                .filter(StaffInvitationService::isUsable).orElseThrow(InvalidInvitationException::new);
        return new InvitationResponse(invitation.getStaff().getName(), invitation.getStaff().getEmail());
    }

    @Transactional
    public void accept(String token, String password) {
        var invitation = invitationRepository.findByTokenHashForUpdate(hash(token))
                .filter(StaffInvitationService::isUsable).orElseThrow(InvalidInvitationException::new);
        invitation.getStaff().setPasswordHash(passwords.hash(password));
        invitation.accept(Instant.now());
    }

    private static boolean isUsable(StaffInvitation invitation) {
        return !invitation.isExpired(Instant.now()) && invitation.getStaff().isActive();
    }

    private IssuedInvitation issueLink(StaffInvitation invitation) {
        // 32 random bytes cannot be guessed; URL-safe Base64 keeps them usable in a link.
        var bytes = new byte[32];
        random.nextBytes(bytes);
        var token = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
        invitation.renew(hash(token), Instant.now().plus(VALID_FOR));
        var staff = invitation.getStaff();
        return new IssuedInvitation(staff.getId(), staff.getName(), staff.getEmail(), staff.isActive(), token);
    }

    // The token is long and random, so a fast hash is enough. BCrypt hashes could not be looked up in the database.
    private static String hash(String token) {
        try {
            var digest = MessageDigest.getInstance("SHA-256").digest(token.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException(exception);
        }
    }
}
