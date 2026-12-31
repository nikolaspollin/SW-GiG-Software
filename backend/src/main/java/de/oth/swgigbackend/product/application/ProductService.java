package de.oth.swgigbackend.product.application;

import de.oth.swgigbackend.allergen.api.AllergenResponse;
import de.oth.swgigbackend.allergen.application.AllergenNotFoundException;
import de.oth.swgigbackend.allergen.domain.Allergen;
import de.oth.swgigbackend.allergen.persistence.AllergenRepository;
import de.oth.swgigbackend.category.application.ArchivedCategoryException;
import de.oth.swgigbackend.category.application.CategoryNotFoundException;
import de.oth.swgigbackend.category.domain.Category;
import de.oth.swgigbackend.category.persistence.CategoryRepository;
import de.oth.swgigbackend.extra.api.ExtraDetails;
import de.oth.swgigbackend.extra.domain.Extra;
import de.oth.swgigbackend.menu.domain.LifecycleStatus;
import de.oth.swgigbackend.product.api.CategoryProductResponse;
import de.oth.swgigbackend.product.api.ProductRequest;
import de.oth.swgigbackend.product.api.ProductResponse;
import de.oth.swgigbackend.product.domain.Product;
import de.oth.swgigbackend.product.persistence.ProductRepository;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.Collection;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Stream;

@Service
public class ProductService {
    private final ProductRepository productRepository;
    private final CategoryRepository categoryRepository;
    private final AllergenRepository allergenRepository;
    private final ApplicationEventPublisher events;

    public ProductService(ProductRepository productRepository, CategoryRepository categoryRepository,
                          AllergenRepository allergenRepository, ApplicationEventPublisher events) {
        this.productRepository = productRepository;
        this.categoryRepository = categoryRepository;
        this.allergenRepository = allergenRepository;
        this.events = events;
    }

    @Transactional(readOnly = true)
    public Page<ProductResponse> getProducts(String name, LifecycleStatus lifecycleStatus,
                                             Boolean available, Pageable pageable) {
        // Treat SQL LIKE wildcards in the search term as literal characters.
        String pattern = "%" + name.strip().replace("!", "!!").replace("%", "!%").replace("_", "!_") + "%";

        return productRepository.search(pattern, lifecycleStatus, available, pageable)
                .map(ProductResponse::from);
    }

    @Transactional(readOnly = true)
    public List<CategoryProductResponse> getProductsByCategory(UUID categoryId) {
        if (!categoryRepository.existsById(categoryId))
            throw new CategoryNotFoundException();

        return productRepository.findAllByCategoryId(categoryId)
                .stream()
                .map(CategoryProductResponse::from)
                .toList();
    }

    @Transactional(readOnly = true)
    public List<Product> getActiveProductsByCategoryIds(Collection<UUID> categoryIds, Set<UUID> excludedAllergenIds) {
        if (categoryIds.isEmpty()) return List.of();

        // Include unavailable products so guests can still see them on the menu.
        if (!excludedAllergenIds.isEmpty()) {
            return productRepository.findProductsExcludingAllergens(
                    categoryIds, LifecycleStatus.ACTIVE, excludedAllergenIds);
        }

        return productRepository.findAllByCategoryIdInAndLifecycleStatusOrderByNameAscIdAsc(
                categoryIds, LifecycleStatus.ACTIVE);
    }

    // Include inactive products so existing cart items can still report why they are unavailable.
    @Transactional(readOnly = true)
    public List<CatalogProduct> getCatalogProducts() {
        return productRepository.findAllWithCategory().stream()
                .map(product -> {
                    var category = product.getCategory();
                    boolean active = product.getLifecycleStatus() == LifecycleStatus.ACTIVE
                            && category.getLifecycleStatus() == LifecycleStatus.ACTIVE;

                    // Every product offers its category's extras alongside its own.
                    var extras = Stream.concat(category.getExtras().stream(), product.getExtras().stream())
                            .map(Extra::values)
                            .toList();
                    return new CatalogProduct(product.getId(), product.getName(), product.getPrice(),
                            active, product.isAvailable(), extras, AllergenResponse.fromAll(product.getAllergens()));
                })
                .toList();
    }

    @Transactional(readOnly = true)
    public ProductResponse getProduct(UUID productId) {
        return ProductResponse.from(requireProduct(productId));
    }

    @Transactional
    public ProductResponse createProduct(ProductRequest request) {
        if (request.lifecycleStatus() == LifecycleStatus.ARCHIVED)
            throw new ArchivedProductException();

        var category = requireAssignableCategory(request.categoryId());

        var product = new Product(request.name(), request.description(), request.price(),
                request.lifecycleStatus(), request.available(), category);
        // Check if allergenIds are valid
        product.setAllergens(requireAllergens(request.allergenIds()));
        product.replaceExtras(ExtraDetails.toDomainList(request.extras()));

        return ProductResponse.from(productRepository.save(product));
    }

    @Transactional
    public ProductResponse updateProduct(UUID productId, ProductRequest request) {
        var product = productRepository.findByIdForUpdate(productId).orElseThrow(ProductNotFoundException::new);

        // Archived state should only be created through delete call
        if (product.getLifecycleStatus() == LifecycleStatus.ARCHIVED || request.lifecycleStatus() == LifecycleStatus.ARCHIVED)
            throw new ArchivedProductException();

        // Existing associations survive category archiving. A move requires an assignable category.
        var category = product.getCategory();
        if (!category.getId().equals(request.categoryId()))
            category = requireAssignableCategory(request.categoryId());

        boolean wasAvailableForSale = product.isAvailable() && product.getLifecycleStatus() == LifecycleStatus.ACTIVE;

        // An omitted list preserves assignments. An explicit empty list removes them.
        if (request.allergenIds() != null)
            product.setAllergens(requireAllergens(request.allergenIds()));
        product.replaceExtras(ExtraDetails.toDomainList(request.extras()));

        // Database entry stays up to date as JPA object is requested through requireProduct
        product.update(request.name(), request.description(), request.price(),
                request.lifecycleStatus(), request.available(), category);
        publishSoldOutIfNeeded(product, wasAvailableForSale);

        return ProductResponse.from(product);
    }

    @Transactional
    public void changeAvailability(UUID productId, boolean available) {
        var product = requireProduct(productId);
        if (product.getLifecycleStatus() != LifecycleStatus.ACTIVE)
            throw new InactiveProductException();

        boolean wasAvailableForSale = product.isAvailable();
        product.changeAvailability(available);
        publishSoldOutIfNeeded(product, wasAvailableForSale);
    }

    @Transactional
    public void deleteProduct(UUID productId) {
        requireProduct(productId).archive();
    }

    private void publishSoldOutIfNeeded(Product product, boolean wasAvailableForSale) {
        if (wasAvailableForSale && !product.isAvailable() && product.getLifecycleStatus() == LifecycleStatus.ACTIVE)
            events.publishEvent(new ProductSoldOut(product.getId(), product.getName()));
    }

    private Product requireProduct(UUID productId) {
        return productRepository.findById(productId).orElseThrow(ProductNotFoundException::new);
    }

    private Category requireAssignableCategory(UUID categoryId) {
        // Keep the category's status stable until the new association is committed.
        var category = categoryRepository.findByIdForUpdate(categoryId).orElseThrow(CategoryNotFoundException::new);

        if (category.getLifecycleStatus() == LifecycleStatus.ARCHIVED)
            throw new ArchivedCategoryException("Archived categories cannot be assigned to a product");

        return category;
    }

    // Require all selected allergens to exist and lock them against deletion during assignment.
    private List<Allergen> requireAllergens(Set<UUID> allergenIds) {
        if (allergenIds == null || allergenIds.isEmpty()) return List.of();

        var allergens = allergenRepository.findAllByIdForUpdate(allergenIds);
        if (allergens.size() != allergenIds.size())
            throw new AllergenNotFoundException();

        return allergens;
    }

    public record CatalogProduct(UUID id, String name, BigDecimal price, boolean active, boolean available,
                                 List<Extra.Values> extras, List<AllergenResponse> allergens) {}
}
