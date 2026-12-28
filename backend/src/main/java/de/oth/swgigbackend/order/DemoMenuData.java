package de.oth.swgigbackend.order;

import de.oth.swgigbackend.category.domain.Category;
import de.oth.swgigbackend.category.persistence.CategoryRepository;
import de.oth.swgigbackend.menu.domain.Menu;
import de.oth.swgigbackend.menu.domain.MenuCategory;
import de.oth.swgigbackend.menu.domain.RegularServingDays;
import de.oth.swgigbackend.menu.domain.ServingTimeWindow;
import de.oth.swgigbackend.menu.persistence.MenuCategoryRepository;
import de.oth.swgigbackend.menu.persistence.MenuRepository;
import de.oth.swgigbackend.preparation.domain.PreparationStation;
import de.oth.swgigbackend.preparation.domain.RoutingRule;
import de.oth.swgigbackend.preparation.persistence.PreparationStationRepository;
import de.oth.swgigbackend.preparation.persistence.RoutingRuleRepository;
import de.oth.swgigbackend.product.domain.Product;
import de.oth.swgigbackend.product.persistence.ProductRepository;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.DayOfWeek;
import java.time.LocalTime;
import java.util.EnumSet;
import java.util.List;

import static de.oth.swgigbackend.menu.domain.LifecycleStatus.ACTIVE;

/**
 * Sample menu for trying out cart and order locally: one dish for the kitchen and one drink
 * for the bar. Only created once, so changes made in the admin pages are kept.
 */
@Component
@Profile("demo-data")
class DemoMenuData implements ApplicationRunner {
    private static final String MAINS = "demo-mains";
    private static final String DRINKS = "demo-drinks";

    private final CategoryRepository categories;
    private final ProductRepository products;
    private final MenuRepository menus;
    private final MenuCategoryRepository assignments;
    private final PreparationStationRepository stations;
    private final RoutingRuleRepository rules;

    DemoMenuData(CategoryRepository categories, ProductRepository products,
                 MenuRepository menus, MenuCategoryRepository assignments,
                 PreparationStationRepository stations, RoutingRuleRepository rules) {
        this.categories = categories;
        this.products = products;
        this.menus = menus;
        this.assignments = assignments;
        this.stations = stations;
        this.rules = rules;
    }

    @Override
    @Transactional
    public void run(ApplicationArguments args) {
        if (categories.existsByInternalName(MAINS)) {
            return;
        }

        var mains = categories.save(new Category("Hauptgerichte", MAINS, ACTIVE));
        var drinks = categories.save(new Category("Getränke", DRINKS, ACTIVE));
        products.save(new Product("Pasta", "Mit Tomatensauce", new BigDecimal("12.50"), ACTIVE, true, mains));
        products.save(new Product("Mineralwasser", "0,5 l", new BigDecimal("3.20"), ACTIVE, true, drinks));

        // Keep the example orderable at any time on a fresh demo database.
        if (menus.count() == 0) {
            var menu = menus.save(new Menu("Demo-Speisekarte", ACTIVE,
                    new RegularServingDays(EnumSet.allOf(DayOfWeek.class)),
                    new ServingTimeWindow(LocalTime.MIDNIGHT, LocalTime.MIDNIGHT)));
            assignments.saveAll(List.of(new MenuCategory(menu, mains, 1, null),
                    new MenuCategory(menu, drinks, 2, null)));
        }

        var kitchen = stations.save(new PreparationStation("Küche", PreparationStation.Type.KITCHEN, true, true, 6));
        var bar = stations.save(new PreparationStation("Schänke", PreparationStation.Type.BAR, true, true, 3));
        rules.save(new RoutingRule(kitchen, RoutingRule.TargetType.CATEGORY, mains.getId(), true));
        rules.save(new RoutingRule(bar, RoutingRule.TargetType.CATEGORY, drinks.getId(), true));
    }
}
