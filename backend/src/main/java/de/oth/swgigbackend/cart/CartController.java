package de.oth.swgigbackend.cart;

import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import java.util.UUID;

@RestController
@RequestMapping("/api/order-drafts")
public class CartController {
    private static final String BEARER_PREFIX = "Bearer ";

    private final CartService cartService;

    public CartController(CartService cartService) {
        this.cartService = cartService;
    }

    // A cart belongs to one table, so it must never end up in a shared cache.
    @ModelAttribute
    void disableCaching(HttpServletResponse response) {
        response.setHeader(HttpHeaders.CACHE_CONTROL, "no-store");
    }

    @GetMapping("/current")
    public CartDtos.DraftView getCart(
            @RequestHeader(value = HttpHeaders.AUTHORIZATION, required = false) String authorization) {
        return cartService.getCart(token(authorization));
    }

    @PostMapping("/current/items")
    @ResponseStatus(HttpStatus.CREATED)
    public CartDtos.DraftView addItem(
            @RequestHeader(value = HttpHeaders.AUTHORIZATION, required = false) String authorization,
            @Valid @RequestBody CartDtos.ItemInput input) {
        return cartService.addItem(token(authorization), input);
    }

    @PutMapping("/current/items/{itemId}")
    public CartDtos.DraftView updateItem(
            @RequestHeader(value = HttpHeaders.AUTHORIZATION, required = false) String authorization,
            @PathVariable UUID itemId,
            @Valid @RequestBody CartDtos.ItemInput input) {
        return cartService.updateItem(token(authorization), itemId, input);
    }

    @DeleteMapping("/current/items/{itemId}")
    public CartDtos.DraftView removeItem(
            @RequestHeader(value = HttpHeaders.AUTHORIZATION, required = false) String authorization,
            @PathVariable UUID itemId) {
        return cartService.removeItem(token(authorization), itemId);
    }

    @PostMapping("/current/validate")
    public CartDtos.DraftView validate(
            @RequestHeader(value = HttpHeaders.AUTHORIZATION, required = false) String authorization) {
        return cartService.validateForSubmission(token(authorization));
    }

    // Used by the item editor to show the current price and extras of a product.
    @GetMapping("/products/{productId}")
    public CartCatalog.Product getProduct(
            @RequestHeader(value = HttpHeaders.AUTHORIZATION, required = false) String authorization,
            @PathVariable UUID productId) {
        return cartService.getProduct(token(authorization), productId);
    }

    private static String token(String authorization) {
        if (authorization == null || !authorization.startsWith(BEARER_PREFIX)
                || authorization.substring(BEARER_PREFIX.length()).isBlank()) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "A valid guest access token is required.");
        }
        return authorization.substring(BEARER_PREFIX.length());
    }
}
