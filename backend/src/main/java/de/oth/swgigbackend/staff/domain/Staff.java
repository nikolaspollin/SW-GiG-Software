package de.oth.swgigbackend.staff.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.JoinTable;
import jakarta.persistence.ManyToMany;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import jakarta.persistence.Version;
import org.hibernate.annotations.ColumnDefault;

import java.util.HashSet;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;

/** A restaurant employee who signs in with an email address and works in one or more roles. */
@Entity
@Table(name = "staff", uniqueConstraints = @UniqueConstraint(name = "uk_staff_email", columnNames = "email"))
public class Staff {
    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(nullable = false, length = 120)
    private String name;

    @Column(nullable = false, length = 255)
    private String email;

    @Column(name = "password_hash", nullable = false, length = 100)
    private String passwordHash;

    @Column(nullable = false)
    private boolean active = true;

    // Accounts already in the database start with notifications disabled.
    @ColumnDefault("false")
    @Column(nullable = false)
    private boolean procurementContact;

    // Keeps simultaneous saves from undoing each other, e.g. a password change must not reactivate an account.
    // The default fills accounts that are already in the database.
    @Version
    @ColumnDefault("0")
    @Column(nullable = false)
    private long version;

    // Roles are needed on every request to check permissions, so they are loaded with the staff member.
    @ManyToMany(fetch = FetchType.EAGER)
    @JoinTable(name = "staff_roles",
            joinColumns = @JoinColumn(name = "staff_id"),
            inverseJoinColumns = @JoinColumn(name = "role_id"))
    private Set<Role> roles = new HashSet<>();

    protected Staff() {}

    public Staff(String name, String email, String passwordHash, Set<Role> roles) {
        this.name = name;
        this.email = normalizeEmail(email);
        this.passwordHash = passwordHash;
        this.roles = new HashSet<>(roles);
    }

    public static String normalizeEmail(String email) {
        return email.trim().toLowerCase(Locale.ROOT);
    }

    public UUID getId() { return id; }
    public String getName() { return name; }
    public String getEmail() { return email; }
    public String getPasswordHash() { return passwordHash; }
    public boolean isActive() { return active; }
    public boolean isProcurementContact() { return procurementContact; }
    public long getVersion() { return version; }
    public Set<Role> getRoles() { return Set.copyOf(roles); }

    public void setName(String name) { this.name = name; }
    public void setEmail(String email) { this.email = normalizeEmail(email); }
    public void setPasswordHash(String passwordHash) { this.passwordHash = passwordHash; }
    public void setActive(boolean active) { this.active = active; }
    public void setProcurementContact(boolean procurementContact) { this.procurementContact = procurementContact; }
    public void setRoles(Set<Role> roles) { this.roles = new HashSet<>(roles); }
}
