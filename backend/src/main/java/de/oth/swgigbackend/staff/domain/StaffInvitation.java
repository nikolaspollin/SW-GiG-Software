package de.oth.swgigbackend.staff.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.OneToOne;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;

import java.time.Instant;
import java.util.UUID;

/** Invitation of a new staff member to choose their own password with an expiring single-use link. */
@Entity
@Table(name = "staff_invitations", uniqueConstraints = {
        @UniqueConstraint(name = "uk_staff_invitation_staff", columnNames = "staff_id"),
        @UniqueConstraint(name = "uk_staff_invitation_token", columnNames = "token_hash")})
public class StaffInvitation {
    public enum Status { NOT_SENT, SENT, EXPIRED }

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @OneToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "staff_id", nullable = false)
    private Staff staff;

    // Only the hash is stored, so a leaked database contains no usable links. Null means there is no valid link.
    @Column(name = "token_hash", length = 64)
    private String tokenHash;

    private Instant expiresAt;

    private Instant sentAt;

    private Instant acceptedAt;

    protected StaffInvitation() {}

    public StaffInvitation(Staff staff) {
        this.staff = staff;
    }

    // Replacing the hash makes every earlier link of this person invalid.
    public void renew(String tokenHash, Instant expiresAt) {
        this.tokenHash = tokenHash;
        this.expiresAt = expiresAt;
        this.sentAt = null;
    }

    public void withdrawLink() {
        renew(null, null);
    }

    public void markSent(Instant now) {
        sentAt = now;
    }

    // Removing the hash makes the link single-use.
    public void accept(Instant now) {
        tokenHash = null;
        acceptedAt = now;
    }

    public boolean isOpen() { return acceptedAt == null; }

    public boolean isExpired(Instant now) { return expiresAt != null && !now.isBefore(expiresAt); }

    public Status getStatus(Instant now) {
        if (sentAt == null) return Status.NOT_SENT;
        return isExpired(now) ? Status.EXPIRED : Status.SENT;
    }

    public UUID getId() { return id; }
    public Staff getStaff() { return staff; }
}
