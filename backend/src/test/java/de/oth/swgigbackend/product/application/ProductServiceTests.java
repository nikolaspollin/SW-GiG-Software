package de.oth.swgigbackend.product.application;

import de.oth.swgigbackend.allergen.persistence.AllergenRepository;
import de.oth.swgigbackend.category.application.ArchivedCategoryException;
import de.oth.swgigbackend.category.application.CategoryNotFoundException;
import de.oth.swgigbackend.category.domain.Category;
import de.oth.swgigbackend.category.persistence.CategoryRepository;
import de.oth.swgigbackend.menu.domain.LifecycleStatus;
import de.oth.swgigbackend.product.api.ProductRequest;
import de.oth.swgigbackend.product.domain.Product;
import de.oth.swgigbackend.product.persistence.ProductRepository;
import org.junit.jupiter.api.Test;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class ProductServiceTests {
    private final UUID productId = UUID.randomUUID();
    private final UUID categoryId = UUID.randomUUID();
    private final ProductRepository products = mock(ProductRepository.class);
    private final CategoryRepository categories = mock(CategoryRepository.class);
    private final AllergenRepository allergens = mock(AllergenRepository.class);
    private final ApplicationEventPublisher events = mock(ApplicationEventPublisher.class);
    private final ProductService service = new ProductService(products, categories, allergens, events);

    // Saving an edit can change the fixed price, availability and owning category together.
    @Test
    void updatesProductAndCategory() {
        var product = product(category(categoryId, LifecycleStatus.ACTIVE));
        var destinationId = UUID.randomUUID();
        var destination = category(destinationId, LifecycleStatus.DRAFT);
        when(products.findByIdForUpdate(productId)).thenReturn(Optional.of(product));
        when(categories.findByIdForUpdate(destinationId)).thenReturn(Optional.of(destination));

        var request = new ProductRequest("Cappuccino", "Mit Milchschaum", new BigDecimal("3.70"),
                LifecycleStatus.ACTIVE, false, destinationId, null, null);
        var response = service.updateProduct(productId, request);

        assertThat(response.price()).isEqualByComparingTo("3.70");
        assertThat(response.available()).isFalse();
        assertThat(response.category().id()).isEqualTo(destinationId);
        assertThat(product.getCategory()).isSameAs(destination);

        // Saving the same unavailable state again does not announce a second stockout.
        service.updateProduct(productId, request);
        verify(events).publishEvent(new ProductSoldOut(productId, "Cappuccino"));
    }

    // A product must reference a category that already exists.
    @Test
    void rejectsCreationWithUnknownCategory() {
        when(categories.findByIdForUpdate(categoryId)).thenReturn(Optional.empty());
        var request = new ProductRequest("Cappuccino", null, new BigDecimal("3.20"),
                LifecycleStatus.DRAFT, true, categoryId, null, null);

        assertThatThrownBy(() -> service.createProduct(request))
                .isInstanceOf(CategoryNotFoundException.class);
        verify(products, never()).save(any());
    }

    // An archived destination must be rejected before applying any part of the edit.
    @Test
    void rejectsMoveToArchivedCategory() {
        var originalCategory = category(categoryId, LifecycleStatus.ACTIVE);
        var product = product(originalCategory);
        var destinationId = UUID.randomUUID();
        var destination = category(destinationId, LifecycleStatus.ARCHIVED);
        when(products.findByIdForUpdate(productId)).thenReturn(Optional.of(product));
        when(categories.findByIdForUpdate(destinationId)).thenReturn(Optional.of(destination));

        var request = new ProductRequest("Cappuccino", null, new BigDecimal("3.70"),
                LifecycleStatus.ACTIVE, false, destinationId, null, null);
        assertThatThrownBy(() -> service.updateProduct(productId, request))
                .isInstanceOf(ArchivedCategoryException.class);

        assertThat(product.getCategory()).isSameAs(originalCategory);
        assertThat(product.getPrice()).isEqualByComparingTo("3.20");
    }

    // DELETE retains the product as archived and subsequent updates cannot reactivate it.
    @Test
    void archivesProductAndBlocksReactivation() {
        var product = product(category(categoryId, LifecycleStatus.ACTIVE));
        when(products.findById(productId)).thenReturn(Optional.of(product));
        when(products.findByIdForUpdate(productId)).thenReturn(Optional.of(product));

        service.deleteProduct(productId);
        assertThat(service.getProduct(productId).lifecycleStatus()).isEqualTo(LifecycleStatus.ARCHIVED);

        var request = new ProductRequest("Cappuccino", null, new BigDecimal("3.20"),
                LifecycleStatus.ACTIVE, true, categoryId, null, null);
        assertThatThrownBy(() -> service.updateProduct(productId, request))
                .isInstanceOf(ArchivedProductException.class);

        assertThat(product.getLifecycleStatus()).isEqualTo(LifecycleStatus.ARCHIVED);
        verify(products, never()).delete(any());
    }

    private Product product(Category category) {
        var product = new Product("Cappuccino", null, new BigDecimal("3.20"), LifecycleStatus.ACTIVE, true, category);
        ReflectionTestUtils.setField(product, "id", productId);
        return product;
    }

    private static Category category(UUID id, LifecycleStatus status) {
        var category = mock(Category.class);
        when(category.getId()).thenReturn(id);
        when(category.getLifecycleStatus()).thenReturn(status);
        return category;
    }
}
