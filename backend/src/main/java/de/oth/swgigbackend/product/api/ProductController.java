package de.oth.swgigbackend.product.api;

import de.oth.swgigbackend.menu.domain.LifecycleStatus;
import de.oth.swgigbackend.product.application.ProductService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Size;
import org.springframework.data.domain.Pageable;
import org.springframework.data.web.PageableDefault;
import org.springframework.data.web.PagedModel;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

@RestController
@RequestMapping("/products")
@PreAuthorize("hasRole('MANAGER')")
public class ProductController {
    private final ProductService productService;

    public ProductController(ProductService productService) {
        this.productService = productService;
    }

    @GetMapping
    @PreAuthorize("isAuthenticated()")
    public PagedModel<ProductResponse> getProducts(
            @RequestParam(defaultValue = "") @Size(max = 255) String name,
            @RequestParam(required = false) LifecycleStatus lifecycleStatus,
            @RequestParam(required = false) Boolean available,
            @PageableDefault(size = 20, sort = {"name", "id"}) Pageable pageable) {
        return new PagedModel<>(productService.getProducts(name, lifecycleStatus, available, pageable));
    }

    @GetMapping("/{productId}")
    @PreAuthorize("isAuthenticated()")
    public ProductResponse getProduct(@PathVariable UUID productId) {
        return productService.getProduct(productId);
    }

    @PostMapping
    public ProductResponse createProduct(@Valid @RequestBody ProductRequest request) {
        return productService.createProduct(request);
    }

    @PutMapping("/{productId}")
    public ProductResponse updateProduct(@PathVariable UUID productId,
                                         @Valid @RequestBody ProductRequest request) {
        return productService.updateProduct(productId, request);
    }

    @PutMapping("/{productId}/availability")
    @PreAuthorize("isAuthenticated()")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void changeAvailability(@PathVariable UUID productId,
                                   @Valid @RequestBody ProductRequest.Availability request) {
        productService.changeAvailability(productId, request.available());
    }

    @DeleteMapping("/{productId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void deleteProduct(@PathVariable UUID productId) {
        productService.deleteProduct(productId);
    }
}
