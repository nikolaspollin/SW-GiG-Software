package de.oth.swgigbackend.preparation.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;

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
        this.acceptingOrders = active && acceptingOrders;
        this.capacity = capacity;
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
}
