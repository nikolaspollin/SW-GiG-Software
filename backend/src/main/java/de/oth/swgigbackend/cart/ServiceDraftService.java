package de.oth.swgigbackend.cart;

import de.oth.swgigbackend.cart.OpenTables.OpenTable;
import de.oth.swgigbackend.cart.ServiceDraftDtos.TableDraftView;
import de.oth.swgigbackend.cart.ServiceDraftDtos.TableView;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.time.Instant;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * Draft orders that service staff take for a table. Staff work on the same cart as the table's
 * guests, so CartService applies the same validation and prices to both.
 */
@Service
public class ServiceDraftService {
    private static final Pattern NUMBER = Pattern.compile("\\d+");
    // "Tisch 2" comes before "Tisch 10".
    private static final Comparator<TableView> BY_TABLE_NAME = Comparator
            .comparing((TableView table) -> sortableName(table.tableName()))
            .thenComparing(TableView::sessionId);

    private final OpenTables openTables;
    private final OrderDraftRepository drafts;
    private final CartService cartService;
    private final CartCatalog catalog;

    public ServiceDraftService(OpenTables openTables, OrderDraftRepository drafts, CartService cartService,
                               CartCatalog catalog) {
        this.openTables = openTables;
        this.drafts = drafts;
        this.cartService = cartService;
        this.catalog = catalog;
    }

    // Only open tables are searched, so there are never more rows than tables in the restaurant.
    @Transactional(readOnly = true)
    public Page<TableView> searchTables(String tableName, boolean withDraft, Instant from, Instant until,
                                        Pageable pageable) {
        var order = tableOrder(pageable.getSort());
        var tables = openTables.findAll().stream()
                .filter(table -> containsIgnoreCase(table.tableName(), tableName))
                .toList();
        Map<UUID, OrderDraft> draftBySession = drafts
                .findFilledBySessionIds(tables.stream().map(OpenTable::sessionId).toList()).stream()
                .collect(Collectors.toMap(draft -> draft.sessionId, Function.identity()));

        boolean draftRequired = withDraft || from != null || until != null;
        var matches = tables.stream()
                .filter(table -> !draftRequired || draftBySession.containsKey(table.sessionId()))
                .map(table -> tableView(table, draftBySession.get(table.sessionId())))
                .filter(table -> from == null || table.updatedAt() != null && !table.updatedAt().isBefore(from))
                .filter(table -> until == null || table.updatedAt() != null && table.updatedAt().isBefore(until))
                .sorted(order)
                .toList();
        return page(matches, pageable);
    }

    public TableDraftView getDraft(UUID sessionId) {
        return forOpenTable(sessionId, cartService::getCart);
    }

    public TableDraftView addItem(UUID sessionId, CartDtos.ItemInput input) {
        return forOpenTable(sessionId, id -> cartService.addItem(id, input));
    }

    public TableDraftView updateItem(UUID sessionId, UUID itemId, CartDtos.ItemInput input) {
        return forOpenTable(sessionId, id -> cartService.updateItem(id, itemId, input));
    }

    public TableDraftView removeItem(UUID sessionId, UUID itemId) {
        return forOpenTable(sessionId, id -> cartService.removeItem(id, itemId));
    }

    // Products that can be ordered right now, by name.
    public Page<CartCatalog.Product> searchProducts(String name, Pageable pageable) {
        var matches = catalog.products().stream()
                .filter(product -> product.active() && product.available())
                .filter(product -> containsIgnoreCase(product.name(), name))
                .sorted(Comparator.comparing(CartCatalog.Product::name, String.CASE_INSENSITIVE_ORDER)
                        .thenComparing(CartCatalog.Product::id))
                .toList();
        return page(matches, pageable);
    }

    public CartCatalog.Product getProduct(UUID productId) {
        return cartService.getProduct(productId);
    }

    public OpenTable requireOpenTable(UUID sessionId) {
        return openTables.findAll().stream()
                .filter(open -> open.sessionId().equals(sessionId))
                .findFirst()
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.CONFLICT,
                        "The table has no open dining session."));
    }

    private TableDraftView forOpenTable(UUID sessionId, Function<UUID, CartDtos.DraftView> action) {
        var table = requireOpenTable(sessionId);
        return new TableDraftView(table.sessionId(), table.tableName(), action.apply(sessionId));
    }

    private static TableView tableView(OpenTable table, OrderDraft draft) {
        if (draft == null) {
            return new TableView(table.sessionId(), table.tableName(), 0, null);
        }
        int servings = draft.items.stream().mapToInt(item -> item.quantity).sum();
        return new TableView(table.sessionId(), table.tableName(), servings, draft.updatedAt);
    }

    private static Comparator<TableView> tableOrder(Sort sort) {
        Comparator<TableView> result = null;
        for (var order : sort) {
            var next = switch (order.getProperty()) {
                case "tableName" -> order.isAscending() ? BY_TABLE_NAME : BY_TABLE_NAME.reversed();
                // Tables without a draft always come last.
                case "updatedAt" -> Comparator.comparing(TableView::updatedAt, Comparator.nullsLast(
                        order.isAscending() ? Comparator.<Instant>naturalOrder() : Comparator.reverseOrder()));
                default -> throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                        "Tables can be sorted by tableName or updatedAt.");
            };
            result = result == null ? next : result.thenComparing(next);
        }
        return result == null ? BY_TABLE_NAME : result.thenComparing(BY_TABLE_NAME);
    }

    private static String sortableName(String tableName) {
        return NUMBER.matcher(tableName.toLowerCase(Locale.ROOT))
                .replaceAll(number -> "0".repeat(Math.max(0, 10 - number.group().length())) + number.group());
    }

    private static boolean containsIgnoreCase(String text, String search) {
        return text.toLowerCase(Locale.ROOT).contains(search.strip().toLowerCase(Locale.ROOT));
    }

    private static <T> Page<T> page(List<T> matches, Pageable pageable) {
        int start = (int) Math.min(pageable.getOffset(), matches.size());
        int end = Math.min(start + pageable.getPageSize(), matches.size());
        return new PageImpl<>(matches.subList(start, end), pageable, matches.size());
    }
}
