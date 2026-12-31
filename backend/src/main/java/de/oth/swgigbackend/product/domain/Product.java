package de.oth.swgigbackend.product.domain;

import de.oth.swgigbackend.allergen.domain.Allergen;
import de.oth.swgigbackend.category.domain.Category;
import de.oth.swgigbackend.extra.domain.Extra;
import de.oth.swgigbackend.menu.domain.LifecycleStatus;
import jakarta.persistence.CascadeType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.JoinTable;
import jakarta.persistence.ManyToMany;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.OneToMany;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;
import org.hibernate.annotations.BatchSize;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

@Entity
@Table(name = "products")
public class Product {
    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @NotBlank
    @Size(max = 255)
    @Column(nullable = false)
    private String name;

    @Size(max = 1000)
    @Column(length = 1000)
    private String description;

    @NotNull
    @PositiveOrZero
    @Digits(integer = 10, fraction = 2)
    @Column(nullable = false, precision = 12, scale = 2)
    private BigDecimal price;

    @NotNull
    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private LifecycleStatus lifecycleStatus;

    @Column(nullable = false)
    private boolean available;

    @NotNull
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "category_id", nullable = false)
    private Category category;

    // Page the products first because joining allergens can produce multiple rows per product.
    // Hibernate then loads the allergens in batches of up to 32 products.
    @BatchSize(size = 32)
    @ManyToMany
    @JoinTable(name = "product_allergens",
            joinColumns = @JoinColumn(name = "product_id", nullable = false),
            inverseJoinColumns = @JoinColumn(name = "allergen_id", nullable = false))
    private Set<Allergen> allergens = new HashSet<>();

    @BatchSize(size = 32)
    @OneToMany(mappedBy = "product", cascade = CascadeType.ALL, orphanRemoval = true)
    private List<Extra> extras = new ArrayList<>();

    @Version
    private long version;

    protected Product() {}

    public Product(String name, String description, BigDecimal price, LifecycleStatus lifecycleStatus,
                   boolean available, Category category) {
        update(name, description, price, lifecycleStatus, available, category);
    }

    public void update(String name, String description, BigDecimal price, LifecycleStatus lifecycleStatus,
                       boolean available, Category category) {
        this.name = name;
        this.description = description;
        this.price = price;
        this.lifecycleStatus = lifecycleStatus;
        changeAvailability(available);
        this.category = category;
    }

    public void changeAvailability(boolean available) {
        this.available = available;
    }

    public void setAllergens(Collection<Allergen> allergens) {
        // Remove deselected allergens, then add the selections. The set ignores duplicates.
        this.allergens.retainAll(allergens);
        this.allergens.addAll(allergens);
    }

    public void replaceExtras(List<Extra.Values> values) {
        Extra.replace(extras, values, extra -> new Extra(this, extra));
    }

    public void archive() {
        lifecycleStatus = LifecycleStatus.ARCHIVED;
    }

    public UUID getId() { return id; }
    public String getName() { return name; }
    public String getDescription() { return description; }
    public BigDecimal getPrice() { return price; }
    public LifecycleStatus getLifecycleStatus() { return lifecycleStatus; }
    public boolean isAvailable() { return available; }
    public Category getCategory() { return category; }
    public Set<Allergen> getAllergens() { return Set.copyOf(allergens); }
    public List<Extra> getExtras() { return List.copyOf(extras); }
}
