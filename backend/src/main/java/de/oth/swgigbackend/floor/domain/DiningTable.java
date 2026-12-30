package de.oth.swgigbackend.floor.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import jakarta.persistence.Version;

import java.util.UUID;

/** A table in a room with a label guests see and the number of seats. */
@Entity
// "table" is a reserved word in SQL, so the entity and its database table use another name.
@Table(name = "dining_tables",
        uniqueConstraints = @UniqueConstraint(name = "uk_dining_table_room_label", columnNames = {"room_id", "label"}))
public class DiningTable {
    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "room_id", nullable = false)
    private Room room;

    @Column(nullable = false, length = 20)
    private String label;

    @Column(nullable = false)
    private int capacity;

    @Column(nullable = false)
    private boolean active = true;

    @Version
    private long version;

    protected DiningTable() {}

    public DiningTable(Room room, String label, int capacity) {
        this.room = room;
        update(label, capacity);
    }

    public void update(String label, int capacity) {
        this.label = label;
        this.capacity = capacity;
    }

    public UUID getId() { return id; }
    public Room getRoom() { return room; }
    public String getLabel() { return label; }
    public int getCapacity() { return capacity; }
    public boolean isActive() { return active; }
    public long getVersion() { return version; }

    public void setActive(boolean active) { this.active = active; }
}
