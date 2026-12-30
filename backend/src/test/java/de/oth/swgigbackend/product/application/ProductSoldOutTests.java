package de.oth.swgigbackend.product.application;

import de.oth.swgigbackend.category.domain.Category;
import de.oth.swgigbackend.category.persistence.CategoryRepository;
import de.oth.swgigbackend.email.EmailClient;
import de.oth.swgigbackend.menu.domain.LifecycleStatus;
import de.oth.swgigbackend.product.api.ProductRequest;
import de.oth.swgigbackend.staff.api.StaffCreateRequest;
import de.oth.swgigbackend.staff.application.StaffService;
import de.oth.swgigbackend.staff.domain.Role;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.math.BigDecimal;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.timeout;
import static org.mockito.Mockito.verify;

@SpringBootTest(properties = "spring.datasource.url=jdbc:h2:mem:product-stockout-tests;DB_CLOSE_DELAY=-1")
class ProductSoldOutTests {
    @Autowired private CategoryRepository categories;
    @Autowired private ProductService products;
    @Autowired private StaffService staff;
    @MockitoBean private EmailClient emailClient;

    // Exercise the Spring listener and recipient lookup with a simulated delivery failure.
    @Test
    void notifiesActiveProcurementContactsDespiteDeliveryFailure() {
        var category = categories.save(new Category("Getränke", "drinks", LifecycleStatus.ACTIVE));
        var product = products.createProduct(new ProductRequest("Cappuccino", null, new BigDecimal("3.20"),
                LifecycleStatus.ACTIVE, true, category.getId(), null, null));

        createAccount("buyer-one@test.local", true, true);
        createAccount("buyer-two@test.local", true, true);
        createAccount("former-buyer@test.local", false, true);
        createAccount("service@test.local", true, false);
        assertThat(staff.getActiveProcurementEmails())
                .containsExactlyInAnyOrder("buyer-one@test.local", "buyer-two@test.local");

        // Fail the first send regardless of which recipient the database returns first.
        doThrow(new IllegalStateException("Delivery failed")).doNothing()
                .when(emailClient).send(anyString(), anyString(), anyString());

        products.changeAvailability(product.id(), false);

        verify(emailClient, timeout(5000)).send(eq("buyer-one@test.local"), anyString(), contains("Cappuccino"));
        verify(emailClient, timeout(5000)).send(eq("buyer-two@test.local"), anyString(), contains("Cappuccino"));
        assertThat(products.getProduct(product.id()).available()).isFalse();
    }

    private void createAccount(String email, boolean active, boolean procurementContact) {
        staff.createStaff(new StaffCreateRequest("Service", email, "secret-pass", active, Set.of(Role.Name.SERVICE),
                procurementContact));
    }
}
