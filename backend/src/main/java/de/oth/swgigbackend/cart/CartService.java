package de.oth.swgigbackend.cart;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

@Service
@Transactional
public class CartService {
    private static final int MAX_ITEMS_PER_CART = 100;
    private static final String CURRENCY = "EUR";

    private final OrderDraftRepository draftRepository;
    private final GuestSessionAccess guestSessionAccess;
    private final CartCatalog catalog;

    public CartService(OrderDraftRepository draftRepository, GuestSessionAccess guestSessionAccess,
                       CartCatalog catalog) {
        this.draftRepository = draftRepository;
        this.guestSessionAccess = guestSessionAccess;
        this.catalog = catalog;
    }

    // Reading never creates a cart. Until the first item is added an empty cart is returned.
    @Transactional(readOnly = true)
    public CartDtos.DraftView getCart(String token) {
        var sessionId = guestSessionAccess.requireOpenSession(token).id();
        var draft = draftRepository.findBySessionId(sessionId).orElse(null);

        return cartView(draft, productsById());
    }

    @Transactional(readOnly = true)
    public CartCatalog.Product getProduct(String token, UUID productId) {
        guestSessionAccess.requireOpenSession(token);

        var product = productsById().get(productId);
        if (product == null || !product.active()) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND,
                    "Product is no longer available. Remove it from the cart.");
        }
        return product;
    }

    public CartDtos.DraftView addItem(String token, CartDtos.ItemInput input) {
        var sessionId = guestSessionAccess.requireOpenSession(token).id();
        var products = productsById();
        validate(input, products);

        var draft = draftRepository.lockBySessionId(sessionId)
                .orElseGet(() -> draftRepository.saveAndFlush(new OrderDraft(sessionId)));
        if (draft.items.size() >= MAX_ITEMS_PER_CART) {
            throw unprocessable("A cart may contain at most " + MAX_ITEMS_PER_CART + " items.");
        }

        var item = new DraftItem(draft, input.productId());
        item.update(input);
        draft.items.add(item);
        draftRepository.saveAndFlush(draft);

        return cartView(draft, products);
    }

    public CartDtos.DraftView updateItem(String token, UUID itemId, CartDtos.ItemInput input) {
        var draft = lockDraft(guestSessionAccess.requireOpenSession(token).id());
        var item = findItem(draft, itemId);
        if (!item.productId.equals(input.productId())) {
            throw unprocessable("Remove the item and add the new product instead.");
        }

        var products = productsById();
        validate(input, products);
        item.update(input);
        draftRepository.flush();

        return cartView(draft, products);
    }

    public CartDtos.DraftView removeItem(String token, UUID itemId) {
        var draft = lockDraft(guestSessionAccess.requireOpenSession(token).id());
        draft.items.remove(findItem(draft, itemId));
        draftRepository.flush();

        return cartView(draft, productsById());
    }

    // Lets guests check their cart without ordering anything.
    @Transactional(readOnly = true)
    public CartDtos.DraftView validateForSubmission(String token) {
        var sessionId = guestSessionAccess.requireOpenSession(token).id();
        var draft = draftRepository.findBySessionId(sessionId).orElse(null);

        return requireSubmittable(cartView(draft, productsById()));
    }

    /**
     * Blocks other changes and submissions for the table's cart until the order transaction ends.
     * Order submission (US19) calls this first, so two guests cannot order the same items twice.
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public void lockCart(UUID sessionId) {
        draftRepository.lockBySessionId(sessionId);
    }

    /**
     * Checks the cart against the current menu and empties it for the order.
     * Runs inside the order transaction, so a failed order keeps the cart unchanged.
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public CartDtos.DraftView checkOut(UUID sessionId) {
        var draft = draftRepository.lockBySessionId(sessionId).orElse(null);
        var cart = requireSubmittable(cartView(draft, productsById()));

        draft.items.clear();
        draftRepository.flush();
        return cart;
    }

    private static CartDtos.DraftView requireSubmittable(CartDtos.DraftView cart) {
        if (!cart.canSubmit()) {
            throw unprocessable("The cart is empty or contains unavailable/invalid items. Review your cart.");
        }
        return cart;
    }

    private OrderDraft lockDraft(UUID sessionId) {
        return draftRepository.lockBySessionId(sessionId).orElseThrow(CartService::itemNotFound);
    }

    private static DraftItem findItem(OrderDraft draft, UUID itemId) {
        return draft.items.stream()
                .filter(item -> item.id.equals(itemId))
                .findFirst()
                .orElseThrow(CartService::itemNotFound);
    }

    private Map<UUID, CartCatalog.Product> productsById() {
        return catalog.products().stream()
                .collect(Collectors.toMap(CartCatalog.Product::id, Function.identity()));
    }

    private static void validate(CartDtos.ItemInput input, Map<UUID, CartCatalog.Product> products) {
        var extras = new HashMap<UUID, Integer>();
        for (var extra : input.extras()) {
            if (extras.put(extra.extraId(), extra.quantity()) != null) {
                throw unprocessable("An extra may only be selected once per item.");
            }
        }

        var problems = findProblems(products.get(input.productId()), input.quantity(), extras);
        if (!problems.isEmpty()) {
            throw unprocessable(String.join(" ", problems));
        }
    }

    private static List<String> findProblems(CartCatalog.Product product, int quantity, Map<UUID, Integer> extras) {
        var problems = new ArrayList<String>();
        if (quantity < 1 || quantity > 99) {
            problems.add("Quantity must be between 1 and 99.");
        }
        if (product == null || !product.active() || !product.available()) {
            problems.add("Product is no longer available.");
            return problems;
        }

        extras.forEach((extraId, count) -> {
            var extra = product.extras().get(extraId);
            if (extra == null || count < 1 || count > extra.maximumQuantity()) {
                problems.add("An extra is not allowed or exceeds its quantity limit.");
            }
        });
        return problems;
    }

    // Items that no longer match the menu stay in the cart and show their problems.
    // As long as there are any, the cart has no total and cannot be submitted.
    private static CartDtos.DraftView cartView(OrderDraft draft, Map<UUID, CartCatalog.Product> products) {
        if (draft == null) {
            return new CartDtos.DraftView(null, List.of(), money(BigDecimal.ZERO), CURRENCY, false);
        }

        var items = draft.items.stream()
                .map(item -> itemView(item, products.get(item.productId)))
                .toList();
        boolean allValid = items.stream().allMatch(item -> item.errors().isEmpty());
        var total = allValid
                ? money(items.stream().map(CartDtos.ItemView::total).reduce(BigDecimal.ZERO, BigDecimal::add))
                : null;

        return new CartDtos.DraftView(draft.id, items, total, CURRENCY, allValid && !items.isEmpty());
    }

    private static CartDtos.ItemView itemView(DraftItem item, CartCatalog.Product product) {
        var errors = findProblems(product, item.quantity, item.extras);
        var extras = item.extras.entrySet().stream()
                .sorted(Map.Entry.comparingByKey())
                .map(entry -> extraView(entry.getKey(), entry.getValue(), product))
                .toList();

        BigDecimal unitPrice = null;
        BigDecimal total = null;
        if (errors.isEmpty()) {
            unitPrice = product.price();
            for (var extra : extras) {
                unitPrice = unitPrice.add(extra.surcharge().multiply(BigDecimal.valueOf(extra.quantity())));
            }
            unitPrice = money(unitPrice);
            total = money(unitPrice.multiply(BigDecimal.valueOf(item.quantity)));
        }

        var name = product == null ? "Removed product" : product.name();
        return new CartDtos.ItemView(item.id, item.productId, name, item.quantity, item.note, extras,
                unitPrice, total, errors);
    }

    private static CartDtos.ExtraView extraView(UUID extraId, int quantity, CartCatalog.Product product) {
        var extra = product == null ? null : product.extras().get(extraId);
        if (extra == null) {
            return new CartDtos.ExtraView(extraId, "Removed extra", quantity, null);
        }
        return new CartDtos.ExtraView(extraId, extra.name(), quantity, money(extra.surcharge()));
    }

    private static BigDecimal money(BigDecimal amount) {
        return amount.setScale(2);
    }

    private static ResponseStatusException unprocessable(String message) {
        return new ResponseStatusException(HttpStatus.UNPROCESSABLE_ENTITY, message);
    }

    private static ResponseStatusException itemNotFound() {
        return new ResponseStatusException(HttpStatus.NOT_FOUND, "Cart item not found.");
    }
}
