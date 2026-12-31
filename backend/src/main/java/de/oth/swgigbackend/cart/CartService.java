package de.oth.swgigbackend.cart;

import de.oth.swgigbackend.allergen.api.AllergenResponse;
import de.oth.swgigbackend.menu.application.GuestMenuService;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HexFormat;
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
    private final GuestMenuService guestMenuService;

    public CartService(OrderDraftRepository draftRepository, GuestSessionAccess guestSessionAccess,
                       CartCatalog catalog, GuestMenuService guestMenuService) {
        this.draftRepository = draftRepository;
        this.guestSessionAccess = guestSessionAccess;
        this.catalog = catalog;
        this.guestMenuService = guestMenuService;
    }

    // Reading never creates a cart. Until the first item is added an empty cart is returned.
    @Transactional(readOnly = true)
    public CartDtos.DraftView getCart(String token) {
        return getCart(guestSessionAccess.requireOpenSession(token).id());
    }

    // The methods with a session ID are for callers that already checked that the session is open:
    // the guest methods here and service staff (US18). Both work on the same cart with the same rules.
    @Transactional(readOnly = true)
    public CartDtos.DraftView getCart(UUID sessionId) {
        var draft = draftRepository.findBySessionId(sessionId).orElse(null);

        return cartView(draft, productsById());
    }

    @Transactional(readOnly = true)
    public CartCatalog.Product getProduct(String token, UUID productId) {
        guestSessionAccess.requireOpenSession(token);
        return getProduct(productId);
    }

    @Transactional(readOnly = true)
    public CartCatalog.Product getProduct(UUID productId) {
        var product = productsById().get(productId);
        if (product == null || !product.active()) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND,
                    "Product is no longer available. Remove it from the cart.");
        }
        return product;
    }

    public CartDtos.DraftView addItem(String token, CartDtos.ItemInput input) {
        var session = guestSessionAccess.requireOpenSession(token);
        if (!guestMenuService.isOnCurrentMenu(input.productId())) {
            throw unprocessable("This product is no longer on the current menu.");
        }

        return addItem(session.id(), input);
    }

    public CartDtos.DraftView addItem(UUID sessionId, CartDtos.ItemInput input) {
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
        draft.touch();
        draftRepository.saveAndFlush(draft);

        return cartView(draft, products);
    }

    public CartDtos.DraftView updateItem(String token, UUID itemId, CartDtos.ItemInput input) {
        return updateItem(guestSessionAccess.requireOpenSession(token).id(), itemId, input);
    }

    public CartDtos.DraftView updateItem(UUID sessionId, UUID itemId, CartDtos.ItemInput input) {
        var draft = lockDraft(sessionId);
        var item = findItem(draft, itemId);
        if (!item.productId.equals(input.productId())) {
            throw unprocessable("Remove the item and add the new product instead.");
        }

        var products = productsById();
        validate(input, products);
        item.update(input);
        draft.touch();
        draftRepository.flush();

        return cartView(draft, products);
    }

    public CartDtos.DraftView removeItem(String token, UUID itemId) {
        return removeItem(guestSessionAccess.requireOpenSession(token).id(), itemId);
    }

    public CartDtos.DraftView removeItem(UUID sessionId, UUID itemId) {
        var draft = lockDraft(sessionId);
        draft.items.remove(findItem(draft, itemId));
        draft.touch();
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

    /** The checked cart and when its table started filling it, for the order's report data (US33). */
    public record Checkout(CartDtos.DraftView cart, Instant startedAt) {}

    /**
     * Checks the cart against the current menu and empties it for the order.
     * Only the version the guest confirmed is ordered: if it changed in the meantime,
     * the guest gets the current cart to check instead.
     * Runs inside the order transaction, so a failed order keeps the cart unchanged.
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public Checkout checkOut(UUID sessionId, String confirmedVersion) {
        var draft = draftRepository.lockBySessionId(sessionId).orElse(null);
        var cart = requireSubmittable(cartView(draft, productsById()));
        if (!cart.version().equals(confirmedVersion)) {
            throw new CartChangedException(cart);
        }

        var startedAt = draft.createdAt;
        draft.items.clear();
        // The next cart of this table starts its own draft-to-submission time.
        draft.createdAt = null;
        draftRepository.flush();
        return new Checkout(cart, startedAt);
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
            var total = money(BigDecimal.ZERO);
            return new CartDtos.DraftView(null, List.of(), total, CURRENCY, false, version(List.of(), total));
        }

        var items = draft.items.stream()
                .map(item -> itemView(item, products.get(item.productId)))
                .toList();
        boolean allValid = items.stream().allMatch(item -> item.errors().isEmpty());
        var total = allValid
                ? money(items.stream().map(CartDtos.ItemView::total).reduce(BigDecimal.ZERO, BigDecimal::add))
                : null;

        return new CartDtos.DraftView(draft.id, items, total, CURRENCY, allValid && !items.isEmpty(),
                version(items, total));
    }

    // Records print all their fields, so the hash covers everything the guest sees in the cart.
    private static String version(List<CartDtos.ItemView> items, BigDecimal total) {
        try {
            var hash = MessageDigest.getInstance("SHA-256")
                    .digest((items + "|" + total).getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(hash, 0, 16);
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("Every Java runtime supports SHA-256.", exception);
        }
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
        List<AllergenResponse> allergens = product == null ? List.of() : product.allergens();
        return new CartDtos.ItemView(item.id, item.productId, name, item.quantity, item.note, extras,
                allergens, unitPrice, total, errors);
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
