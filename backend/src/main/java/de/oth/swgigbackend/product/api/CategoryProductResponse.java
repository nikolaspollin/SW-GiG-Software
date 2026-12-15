package de.oth.swgigbackend.product.api;

import de.oth.swgigbackend.menu.domain.LifecycleStatus;
import de.oth.swgigbackend.product.domain.Product;

import java.util.UUID;

// Omits redundant category as well as other unnecessary information for the frontend
public record CategoryProductResponse(UUID id, String name, LifecycleStatus lifecycleStatus) {
    public static CategoryProductResponse from(Product product) {
        return new CategoryProductResponse(product.getId(), product.getName(), product.getLifecycleStatus());
    }
}
