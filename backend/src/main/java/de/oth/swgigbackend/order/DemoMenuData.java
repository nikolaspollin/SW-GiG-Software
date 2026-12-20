package de.oth.swgigbackend.order;

import de.oth.swgigbackend.category.domain.Category;
import de.oth.swgigbackend.category.persistence.CategoryRepository;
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
    private final PreparationStationRepository stations;
    private final RoutingRuleRepository rules;

    DemoMenuData(CategoryRepository categories, ProductRepository products,
                 PreparationStationRepository stations, RoutingRuleRepository rules) {
        this.categories = categories;
        this.products = products;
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

        var kitchen = stations.save(new PreparationStation("Küche", PreparationStation.Type.KITCHEN, true, true, 6));
        var bar = stations.save(new PreparationStation("Schänke", PreparationStation.Type.BAR, true, true, 3));
        rules.save(new RoutingRule(kitchen, RoutingRule.TargetType.CATEGORY, mains.getId(), true));
        rules.save(new RoutingRule(bar, RoutingRule.TargetType.CATEGORY, drinks.getId(), true));
    }
}
