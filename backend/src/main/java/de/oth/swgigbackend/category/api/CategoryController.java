package de.oth.swgigbackend.category.api;

import de.oth.swgigbackend.category.application.CategoryService;
import de.oth.swgigbackend.menu.api.dto.MenuResponse;
import de.oth.swgigbackend.product.api.CategoryProductResponse;
import de.oth.swgigbackend.product.application.ProductService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/categories")
@PreAuthorize("hasRole('MANAGER')")
public class CategoryController {
    private final CategoryService categoryService;
    private final ProductService productService;

    public CategoryController(CategoryService categoryService, ProductService productService) {
        this.categoryService = categoryService;
        this.productService = productService;
    }

    @GetMapping
    @PreAuthorize("isAuthenticated()")
    public List<CategoryResponse> getCategories() {
        return categoryService.getCategories();
    }

    @GetMapping("/{categoryId}")
    @PreAuthorize("isAuthenticated()")
    public CategoryResponse getCategory(@PathVariable UUID categoryId) {
        return categoryService.getCategory(categoryId);
    }

    @GetMapping("/{categoryId}/menus")
    @PreAuthorize("isAuthenticated()")
    public List<MenuResponse> getCategoryMenus(@PathVariable UUID categoryId) {
        return categoryService.getCategoryMenus(categoryId);
    }

    @GetMapping("/{categoryId}/products")
    @PreAuthorize("isAuthenticated()")
    public List<CategoryProductResponse> getCategoryProducts(@PathVariable UUID categoryId) {
        return productService.getProductsByCategory(categoryId);
    }

    @PostMapping
    public CategoryResponse createCategory(@Valid @RequestBody CategoryRequest request) {
        return categoryService.createCategory(request);
    }

    @PutMapping("/{categoryId}")
    public CategoryResponse updateCategory(@PathVariable UUID categoryId,
                                           @Valid @RequestBody CategoryRequest request) {
        return categoryService.updateCategory(categoryId, request);
    }

    @DeleteMapping("/{categoryId}")
    public ResponseEntity<Void> deleteCategory(@PathVariable UUID categoryId) {
        categoryService.deleteCategory(categoryId);
        return ResponseEntity.status(HttpStatus.NO_CONTENT).build();
    }
}
