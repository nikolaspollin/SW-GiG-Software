package de.oth.swgigbackend.allergen.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

import java.util.UUID;

/** A centrally managed allergen label shared by products. */
@Entity
@Table(name = "allergens", uniqueConstraints = @UniqueConstraint(name = "uk_allergen_name", columnNames = "name"))
public class Allergen {
    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @NotBlank
    @Size(max = 100)
    @Column(nullable = false)
    private String name;

    protected Allergen() {}

    public Allergen(String name) {
        setName(name);
    }

    public UUID getId() { return id; }
    public String getName() { return name; }

    public void setName(String name) {
        this.name = name.strip();
    }
}
