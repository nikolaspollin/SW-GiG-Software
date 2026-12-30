package de.oth.swgigbackend.extra.domain;

import de.oth.swgigbackend.category.domain.Category;
import de.oth.swgigbackend.product.domain.Product;
import jakarta.persistence.CheckConstraint;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Category and product extras share one table, so a single query can read extras from both sources.
 * The check constraint requires exactly one owner.
 * The UUID identifies the row for updates and stays stable for cart references.
 */
@Entity
@Table(name = "extras", check = @CheckConstraint(name = "ck_extra_owner",
        constraint = "(category_id is not null and product_id is null) "
                + "or (category_id is null and product_id is not null)"))
public class Extra {
    public static final int MAXIMUM_QUANTITY = 10;

    // On create, save() persists the product or category and its extras before the response is built.
    // On update, @GeneratedValue could assign a newly added extra's ID as late as the flush.
    // The constructor assigns the ID so the update response can include it before Hibernate flushes.
    @Id
    private UUID id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "category_id", updatable = false)
    private Category category;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "product_id", updatable = false)
    private Product product;

    @Column(nullable = false, length = 100)
    private String name;

    @Column(nullable = false, precision = 12, scale = 2)
    private BigDecimal surcharge;

    @Column(nullable = false)
    private int maximumQuantity;

    protected Extra() {}

    public Extra(Category category, Values values) {
        this(Objects.requireNonNull(category), null, values);
    }

    public Extra(Product product, Values values) {
        this(null, Objects.requireNonNull(product), values);
    }

    private Extra(Category category, Product product, Values values) {
        this.id = UUID.randomUUID();
        this.category = category;
        this.product = product;
        update(values);
    }

    private void update(Values values) {
        this.name = values.name().strip();
        this.surcharge = values.surcharge();
        this.maximumQuantity = values.maximumQuantity();
    }

    public Values values() {
        return new Values(id, name, surcharge, maximumQuantity);
    }

    /** Updates retained extras in place so their IDs remain valid in existing carts. */
    public static void replace(List<Extra> owned, List<Values> requested, Function<Values, Extra> create) {
        // An omitted list preserves the extras. An empty list removes them all.
        if (requested == null) return;

        // Index the owner's existing extras by ID for matching the request entries.
        var remaining = owned.stream().collect(Collectors.toMap(extra -> extra.id, Function.identity()));
        var updated = new ArrayList<Extra>(requested.size());

        for (var values : requested) {
            // A missing ID marks a new extra.
            if (values.id() == null) {
                // The factory assigns the extra to the correct owner.
                updated.add(create.apply(values));
                continue;
            }

            // Consume each match once to reject foreign and repeated IDs.
            var extra = remaining.remove(values.id());
            if (extra == null) throw new InvalidExtraAssignmentException();

            // Update the existing entity so its ID stays stable.
            extra.update(values);
            updated.add(extra);
        }

        // Replace the contents of the managed list. Orphan removal deletes omitted extras on flush.
        owned.clear();
        owned.addAll(updated);
    }

    /**
     * Domain representation of the data exchanged as {@code ExtraDetails} at the API boundary.
     * The service maps validated DTOs to these values before replacing extras.
     */
    public record Values(UUID id, String name, BigDecimal surcharge, int maximumQuantity) {}
}
