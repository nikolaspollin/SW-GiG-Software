package de.oth.swgigbackend.product.api;

import de.oth.swgigbackend.allergen.api.AllergenResponse;
import de.oth.swgigbackend.category.api.CategoryResponse;
import de.oth.swgigbackend.extra.api.ExtraDetails;
import de.oth.swgigbackend.menu.domain.LifecycleStatus;
import de.oth.swgigbackend.product.domain.Product;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

public record ProductResponse(UUID id, String name, String description, BigDecimal price,
                              LifecycleStatus lifecycleStatus, boolean available, CategoryResponse category,
                              List<AllergenResponse> allergens, List<ExtraDetails> extras) {
    public static ProductResponse from(Product product) {
        return new ProductResponse(
                product.getId(),
                product.getName(),
                product.getDescription(),
                product.getPrice(),
                product.getLifecycleStatus(),
                product.isAvailable(),
                CategoryResponse.from(product.getCategory()),
                AllergenResponse.fromAll(product.getAllergens()),
                product.getExtras().stream().map(ExtraDetails::from).toList());
    }
}
