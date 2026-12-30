package de.oth.swgigbackend.floor.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.OneToMany;
import jakarta.persistence.OrderBy;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import jakarta.persistence.Version;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

/** A dining room of the restaurant that groups its tables, e.g. the main room or the terrace. */
@Entity
@Table(name = "rooms", uniqueConstraints = @UniqueConstraint(name = "uk_room_name", columnNames = "name_key"))
public class Room {
    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(nullable = false, length = 80)
    private String name;

    // Lower-case copy of the name, so the unique constraint also rejects "saal" next to "Saal".
    // Twice as long as the name, because a few letters become two characters in lower case.
    @Column(name = "name_key", nullable = false, length = 160)
    private String nameKey;

    @Column(length = 255)
    private String description;

    @Column(nullable = false)
    private boolean active = true;

    // The table owns the relation (room_id column), the room only reads it.
    @OneToMany(mappedBy = "room")
    @OrderBy("label")
    private List<DiningTable> tables = new ArrayList<>();

    @Version
    private long version;

    protected Room() {}

    public Room(String name, String description) {
        update(name, description);
    }

    public void update(String name, String description) {
        this.name = name;
        this.nameKey = name.toLowerCase(Locale.ROOT);
        this.description = description;
    }

    public UUID getId() { return id; }
    public String getName() { return name; }
    public String getDescription() { return description; }
    public boolean isActive() { return active; }
    public long getVersion() { return version; }
    public List<DiningTable> getTables() { return List.copyOf(tables); }

    public void setActive(boolean active) { this.active = active; }
}
