package de.oth.swgigbackend.menu.api.dto;

import de.oth.swgigbackend.allergen.api.AllergenResponse;
import de.oth.swgigbackend.category.domain.Category;
import de.oth.swgigbackend.menu.domain.Menu;
import de.oth.swgigbackend.product.domain.Product;
import org.springframework.data.web.PagedModel.PageMetadata;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

public record GuestMenuResponse(MenuHeader menu, List<CategorySection> categories, PageMetadata page,
                                List<AllergenResponse> allergenOptions) {

    public record MenuHeader(UUID id, String name) {
        public static MenuHeader from(Menu menu) {
            return new MenuHeader(menu.getId(), menu.getName());
        }
    }

    public record CategorySection(UUID id, String name, List<ProductItem> products) {
        public static CategorySection from(Category category, List<Product> products) {
            return new CategorySection(category.getId(), category.getDisplayName(),
                    products.stream().map(ProductItem::from).toList());
        }
    }

    public record ProductItem(UUID id, String name, String description, BigDecimal price, boolean available,
                              List<AllergenResponse> allergens) {
        private static ProductItem from(Product product) {
            return new ProductItem(product.getId(), product.getName(), product.getDescription(), product.getPrice(),
                    product.isAvailable(), AllergenResponse.fromAll(product.getAllergens()));
        }
    }
}
