package de.oth.swgigbackend.preparation.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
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

/** Assigns one catalog product or category to a preparation station. */
@Entity
@Table(name = "station_routing_rules", uniqueConstraints = @UniqueConstraint(
        name = "uk_routing_rule_target", columnNames = {"target_type", "target_id"}))
public class RoutingRule {
    public enum TargetType { PRODUCT, CATEGORY }

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "station_id", nullable = false)
    private PreparationStation station;

    @Enumerated(EnumType.STRING)
    @Column(name = "target_type", nullable = false)
    private TargetType targetType;

    @Column(name = "target_id", nullable = false)
    private UUID targetId;

    private boolean active;

    @Version
    private long version;

    protected RoutingRule() {}

    public RoutingRule(PreparationStation station, TargetType targetType, UUID targetId, boolean active) {
        update(station, targetType, targetId, active);
    }

    public void update(PreparationStation station, TargetType targetType, UUID targetId, boolean active) {
        this.station = station;
        this.targetType = targetType;
        this.targetId = targetId;
        this.active = active;
    }

    public UUID getId() { return id; }
    public PreparationStation getStation() { return station; }
    public TargetType getTargetType() { return targetType; }
    public UUID getTargetId() { return targetId; }
    public boolean isActive() { return active; }
}
