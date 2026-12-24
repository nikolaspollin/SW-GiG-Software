package de.oth.swgigbackend.preparation.domain;

import de.oth.swgigbackend.staff.domain.Staff;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.JoinTable;
import jakarta.persistence.ManyToMany;
import jakarta.persistence.Table;
import jakarta.persistence.Version;

import java.util.Collection;
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;

/** A kitchen or bar station with its current capacity and order availability. */
@Entity
@Table(name = "preparation_stations")
public class PreparationStation {
    public enum Type { KITCHEN, BAR }

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(nullable = false, length = 120)
    private String name;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private Type type;

    private boolean active;
    private boolean acceptingOrders;
    private int capacity;

    @ManyToMany
    @JoinTable(name = "preparation_station_staff",
            joinColumns = @JoinColumn(name = "station_id"),
            inverseJoinColumns = @JoinColumn(name = "staff_id"))
    private Set<Staff> staff = new HashSet<>();

    @Version
    private long version;

    protected PreparationStation() {}

    public PreparationStation(String name, Type type, boolean active, boolean acceptingOrders, int capacity) {
        update(name, type, active, acceptingOrders, capacity);
    }

    public void update(String name, Type type, boolean active, boolean acceptingOrders, int capacity) {
        this.name = name.strip();
        this.type = type;
        this.active = active;
        changeAvailability(acceptingOrders, capacity);
    }

    public void changeAvailability(boolean acceptingOrders, int capacity) {
        this.acceptingOrders = active && acceptingOrders;
        this.capacity = capacity;
    }

    public void assignStaff(Collection<Staff> members) {
        staff.clear();
        staff.addAll(members);
    }

    public void deactivate() {
        active = false;
        acceptingOrders = false;
    }

    public UUID getId() { return id; }
    public String getName() { return name; }
    public Type getType() { return type; }
    public boolean isActive() { return active; }
    public boolean isAcceptingOrders() { return acceptingOrders; }
    public int getCapacity() { return capacity; }
    public Set<Staff> getStaff() { return Set.copyOf(staff); }
}
