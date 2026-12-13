package de.oth.swgigbackend.menu.domain;

import de.oth.swgigbackend.category.domain.Category;
import jakarta.persistence.AttributeOverride;
import jakarta.persistence.Column;
import jakarta.persistence.Embedded;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Positive;

import java.util.UUID;

@Entity
@Table(name = "menu_categories", uniqueConstraints = {
        @UniqueConstraint(name = "uk_menu_category", columnNames = {"menu_id", "category_id"}),
        @UniqueConstraint(name = "uk_menu_category_order", columnNames = {"menu_id", "display_order"})
})
public class MenuCategory {
    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "menu_id", nullable = false, updatable = false)
    private Menu menu;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "category_id", nullable = false, updatable = false)
    private Category category;

    @Positive
    @Column(name = "display_order", nullable = false)
    private int displayOrder;

    @Valid
    @Embedded
    // Override to allow null values
    @AttributeOverride(name = "startTime", column = @Column(name = "start_time"))
    @AttributeOverride(name = "endTime", column = @Column(name = "end_time"))
    private ServingTimeWindow servingTimeWindow;

    protected MenuCategory() {}

    public MenuCategory(Menu menu, Category category, int displayOrder, ServingTimeWindow servingTimeWindow) {
        this.menu = menu;
        this.category = category;
        update(displayOrder, servingTimeWindow);
    }

    public UUID getId() { return id; }
    public Menu getMenu() { return menu; }
    public Category getCategory() { return category; }
    public int getDisplayOrder() { return displayOrder; }
    public ServingTimeWindow getServingTimeWindow() { return servingTimeWindow; }

    public void update(int displayOrder, ServingTimeWindow servingTimeWindow) {
        this.displayOrder = displayOrder;
        this.servingTimeWindow = servingTimeWindow;
    }
}
