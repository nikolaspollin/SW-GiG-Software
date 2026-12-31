package de.oth.swgigbackend.cart;

import de.oth.swgigbackend.extra.domain.Extra;
import de.oth.swgigbackend.product.application.ProductService;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class ProductCartCatalogTests {
    @Test
    void offersExtrasInTheOrderOfTheProduct() {
        var extras = IntStream.rangeClosed(1, 10)
                .mapToObj(i -> new Extra.Values(UUID.randomUUID(), "Extra " + i, BigDecimal.ONE, 1))
                .toList();
        var products = mock(ProductService.class);
        when(products.getCatalogProducts()).thenReturn(List.of(new ProductService.CatalogProduct(
                UUID.randomUUID(), "Pasta", BigDecimal.TEN, true, true, extras, List.of())));

        var product = new ProductCartCatalog(products).products().getFirst();

        assertThat(product.extras().values()).extracting(CartCatalog.Extra::name)
                .containsExactlyElementsOf(extras.stream().map(Extra.Values::name).toList());
    }
}
