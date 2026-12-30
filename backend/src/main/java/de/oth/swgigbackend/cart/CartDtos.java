package de.oth.swgigbackend.cart;

import de.oth.swgigbackend.allergen.api.AllergenResponse;
import de.oth.swgigbackend.extra.domain.Extra;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

public final class CartDtos {
    private CartDtos() {
    }

    public record ExtraInput(@NotNull UUID extraId, @Min(1) @Max(Extra.MAXIMUM_QUANTITY) int quantity) {}

    // Prices are never accepted from the client, they are always looked up on the server.
    public record ItemInput(@NotNull UUID productId,
                            @Min(1) @Max(99) int quantity,
                            @Size(max = 500) String note,
                            @NotNull @Size(max = 50) List<@NotNull @Valid ExtraInput> extras) {}

    public record ExtraView(UUID extraId, String name, int quantity, BigDecimal surcharge) {}

    public record ItemView(UUID id, UUID productId, String name, int quantity, String note,
                           List<ExtraView> extras, List<AllergenResponse> allergens,
                           BigDecimal unitPrice, BigDecimal total, List<String> errors) {}

    // version changes whenever anything shown in the cart changes, including prices from the menu.
    // An order is only placed for the version the guest confirmed.
    public record DraftView(UUID id, List<ItemView> items, BigDecimal total, String currency,
                            boolean canSubmit, String version) {}
}
