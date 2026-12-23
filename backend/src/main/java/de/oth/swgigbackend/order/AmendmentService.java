package de.oth.swgigbackend.order;

import de.oth.swgigbackend.cart.CartCatalog;
import de.oth.swgigbackend.cart.OpenTables;
import de.oth.swgigbackend.order.AmendmentDtos.AmendmentView;
import de.oth.swgigbackend.order.AmendmentDtos.ChangeInput;
import de.oth.swgigbackend.order.AmendmentDtos.StationAmendmentView;
import de.oth.swgigbackend.order.OrderAmendment.Status;
import de.oth.swgigbackend.preparation.application.PreparationTicketService;
import de.oth.swgigbackend.preparation.application.ProductionNotificationService.AmendmentDecided;
import de.oth.swgigbackend.preparation.domain.PreparationItem;
import de.oth.swgigbackend.preparation.domain.PreparationStation;
import de.oth.swgigbackend.preparation.domain.PreparationTicket;
import de.oth.swgigbackend.preparation.domain.PreparationTicket.ItemChange;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Corrections of submitted orders by service staff. An amendment is applied as a whole: right away
 * while no affected station has started, otherwise once every started station has approved it (US22).
 */
@Service
public class AmendmentService {
    private static final Set<String> SORTABLE = Set.of("createdAt", "updatedAt");

    private final AmendmentRepository amendments;
    private final OrderRepository orders;
    private final OrderService orderService;
    private final PreparationTicketService tickets;
    private final OpenTables openTables;
    private final CartCatalog catalog;
    private final ApplicationEventPublisher events;

    public AmendmentService(AmendmentRepository amendments, OrderRepository orders, OrderService orderService,
                            PreparationTicketService tickets, OpenTables openTables, CartCatalog catalog,
                            ApplicationEventPublisher events) {
        this.amendments = amendments;
        this.orders = orders;
        this.orderService = orderService;
        this.tickets = tickets;
        this.openTables = openTables;
        this.catalog = catalog;
        this.events = events;
    }

    @Transactional(readOnly = true)
    public Page<AmendmentView> search(String tableName, Set<Status> statuses, Instant from, Instant until,
                                      Pageable pageable) {
        if (from != null && until != null && !from.isBefore(until)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Bitte den Zeitraum prüfen.");
        }
        if (pageable.getSort().stream().anyMatch(order -> !SORTABLE.contains(order.getProperty()))) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "Korrekturen lassen sich nach createdAt oder updatedAt sortieren.");
        }
        return amendments.search(statuses, tableName.strip(), from, until, pageable).map(AmendmentView::from);
    }

    @Transactional
    public AmendmentView create(UUID orderId, String author, AmendmentDtos.CreateInput input) {
        var order = orders.findById(orderId).orElseThrow(() ->
                new ResponseStatusException(HttpStatus.NOT_FOUND, "Die Bestellung wurde nicht gefunden."));
        requireOpenTable(order);
        var ticketByItem = lockTickets(orderId);

        var changes = checkChanges(order, null, input.changes(), ticketByItem);
        var amendment = new OrderAmendment(order, author, input.reason().strip(), changes);
        applyIfApproved(amendment, author, ticketByItem);
        return AmendmentView.from(amendments.saveAndFlush(amendment));
    }

    @Transactional
    public AmendmentView edit(UUID id, String editor, AmendmentDtos.EditInput input) {
        var ticketByItem = lockTickets(requireOrderId(id));
        var amendment = requirePending(id);
        requireVersion(amendment, input.version());
        requireOpenTable(amendment.order);

        var changes = checkChanges(amendment.order, id, input.changes(), ticketByItem);
        amendment.edit(editor, input.reason().strip(), changes);
        applyIfApproved(amendment, editor, ticketByItem);
        return AmendmentView.from(amendments.saveAndFlush(amendment));
    }

    // Also possible after the table was closed, so no amendment stays open forever.
    @Transactional
    public AmendmentView cancel(UUID id, String author) {
        lockTickets(requireOrderId(id));
        var amendment = requirePending(id);
        amendment.cancel(author);
        return AmendmentView.from(amendments.saveAndFlush(amendment));
    }

    /** Pending amendments of started tickets that the station has not approved yet. */
    @Transactional(readOnly = true)
    public List<StationAmendmentView> awaitingDecision(UUID stationId, Set<PreparationStation.Type> permittedTypes) {
        var started = tickets.started(stationId, permittedTypes);
        var pendingByOrder = amendments.findByOrderIds(started.stream().map(PreparationTicket::getOrderId).toList())
                .stream()
                .filter(amendment -> amendment.status == Status.PENDING)
                .collect(Collectors.groupingBy(amendment -> amendment.order.id));
        return started.stream()
                .flatMap(ticket -> pendingByOrder.getOrDefault(ticket.getOrderId(), List.of()).stream()
                        .filter(amendment -> !amendment.approvedTickets.contains(ticket.getId()))
                        .map(amendment -> stationView(amendment, ticket)))
                .filter(view -> !view.changes().isEmpty())
                .toList();
    }

    @Transactional
    public void approve(UUID ticketId, UUID id, Set<PreparationStation.Type> permittedTypes, String author,
                        long version) {
        var ticketByItem = lockTickets(requireOrderId(id));
        var amendment = requirePending(id);
        var ticket = requireDecision(amendment, ticketId, permittedTypes, version, ticketByItem);
        requireOpenTable(amendment.order);
        if (affectedTickets(amendment, ticketByItem).stream()
                .anyMatch(affected -> !PreparationTicket.OPEN_STATUSES.contains(affected.getStatus()))) {
            throw conflict("Ein betroffener Auftrag ist schon ausgeliefert oder storniert. "
                    + "Die Korrektur lässt sich nur noch ablehnen.");
        }
        amendment.approve(ticketId, author);
        applyIfApproved(amendment, author, ticketByItem);
        notifyService(amendment, ticket);
    }

    @Transactional
    public void reject(UUID ticketId, UUID id, Set<PreparationStation.Type> permittedTypes, String author,
                       AmendmentDtos.RejectionInput input) {
        var ticketByItem = lockTickets(requireOrderId(id));
        var amendment = requirePending(id);
        var ticket = requireDecision(amendment, ticketId, permittedTypes, input.version(), ticketByItem);
        amendment.reject(author, input.reason().strip());
        notifyService(amendment, ticket);
    }

    private PreparationTicket requireDecision(OrderAmendment amendment, UUID ticketId,
                                              Set<PreparationStation.Type> permittedTypes, long version,
                                              Map<UUID, PreparationTicket> ticketByItem) {
        var ticket = affectedTickets(amendment, ticketByItem).stream()
                .filter(affected -> affected.getId().equals(ticketId))
                .findFirst().orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND,
                        "Die Korrektur betrifft diesen Auftrag nicht."));
        PreparationTicketService.requireAccess(ticket.getStation(), permittedTypes);
        requireVersion(amendment, version);
        if (ticket.getStatus() == PreparationTicket.Status.QUEUED || amendment.approvedTickets.contains(ticketId)) {
            throw conflict("Für diesen Auftrag ist keine Freigabe nötig.");
        }
        return ticket;
    }

    private void notifyService(OrderAmendment amendment, PreparationTicket ticket) {
        var outcome = switch (amendment.status) {
            case APPLIED -> "Korrektur übernommen";
            case REJECTED -> "Korrektur abgelehnt";
            default -> "Korrektur freigegeben, weitere Station offen";
        };
        events.publishEvent(new AmendmentDecided(ticket.getId(), ticket.getOrderId(), ticket.getTableName(),
                ticket.getStation().getName(), outcome));
    }

    private static StationAmendmentView stationView(OrderAmendment amendment, PreparationTicket ticket) {
        var itemIds = ticket.getItems().stream().map(PreparationItem::orderItemId).collect(Collectors.toSet());
        var changes = amendment.changes.stream()
                .filter(change -> itemIds.contains(change.itemId()))
                .map(AmendmentChange::describe)
                .collect(Collectors.joining("\n"));
        return new StationAmendmentView(amendment.id, amendment.version, ticket.getId(), amendment.author,
                amendment.reason, changes);
    }

    private static Set<PreparationTicket> affectedTickets(OrderAmendment amendment,
                                                          Map<UUID, PreparationTicket> ticketByItem) {
        return amendment.changes.stream()
                .map(change -> ticketByItem.get(change.itemId()))
                .collect(Collectors.toSet());
    }

    private void applyIfApproved(OrderAmendment amendment, String author, Map<UUID, PreparationTicket> ticketByItem) {
        var affected = affectedTickets(amendment, ticketByItem);
        if (affected.stream().allMatch(ticket -> ticket.getStatus() == PreparationTicket.Status.QUEUED
                || amendment.approvedTickets.contains(ticket.getId()))) {
            var changes = amendment.changes.stream().collect(Collectors.toMap(AmendmentChange::itemId,
                    change -> new ItemChange(change.quantity(), change.note())));
            affected.forEach(ticket -> ticket.amendItems(changes, amendment.reason));
            amendment.apply(author);
        }
    }

    private List<AmendmentChange> checkChanges(CustomerOrder order, UUID editedId, List<ChangeInput> inputs,
                                               Map<UUID, PreparationTicket> ticketByItem) {
        var currentItems = orderService.view(order).items().stream()
                .collect(Collectors.toMap(OrderDtos.ItemView::id, Function.identity()));
        var pendingItems = pendingItems(order.id, editedId);
        var seen = new HashSet<UUID>();
        var changes = new ArrayList<AmendmentChange>();
        for (var input : inputs) {
            var item = currentItems.get(input.itemId());
            if (item == null) {
                throw invalid("Eine Position gehört nicht zur Bestellung oder wurde schon entfernt.");
            }
            if (!seen.add(item.id())) {
                throw invalid("Jede Position darf nur einmal vorkommen.");
            }
            if (pendingItems.contains(item.id())) {
                throw conflict("Für „" + item.name() + "“ gibt es schon eine offene Korrektur. Bitte diese bearbeiten.");
            }

            int quantity = input.quantity();
            var note = quantity == 0 || input.note() == null ? item.note() : input.note().strip();
            if (quantity == item.quantity() && note.equals(item.note())) {
                throw invalid("Bei „" + item.name() + "“ ändert sich nichts.");
            }
            var ticket = ticketByItem.get(item.id());
            if (ticket == null || !PreparationTicket.OPEN_STATUSES.contains(ticket.getStatus())) {
                throw conflict("„" + item.name() + "“ ist schon ausgeliefert oder storniert.");
            }
            if (quantity > item.quantity()) {
                requireOrderable(item, ticket);
            }
            changes.add(new AmendmentChange(item.id(), item.name(), item.quantity(), item.note(), quantity, note));
        }
        return changes;
    }

    // More servings are new work, so the same limits apply as for a new order.
    private void requireOrderable(OrderDtos.ItemView item, PreparationTicket ticket) {
        var orderable = catalog.products().stream()
                .anyMatch(product -> product.id().equals(item.productId()) && product.active() && product.available());
        if (!orderable) {
            throw invalid("„" + item.name() + "“ ist gerade nicht verfügbar. Die Menge lässt sich nur verringern.");
        }
        if (!ticket.getStation().isAcceptingOrders()) {
            throw invalid("Die Station „" + ticket.getStation().getName()
                    + "“ nimmt gerade keine Bestellungen an. Die Menge lässt sich nur verringern.");
        }
    }

    private Set<UUID> pendingItems(UUID orderId, UUID editedId) {
        return amendments.findByOrderIds(List.of(orderId)).stream()
                .filter(amendment -> amendment.status == Status.PENDING && !amendment.id.equals(editedId))
                .flatMap(amendment -> amendment.changes.stream())
                .map(AmendmentChange::itemId)
                .collect(Collectors.toSet());
    }

    // Everything that amends an order waits here for each other and for its stations.
    // Read amendments only afterwards, otherwise they can be outdated.
    private Map<UUID, PreparationTicket> lockTickets(UUID orderId) {
        var ticketByItem = new HashMap<UUID, PreparationTicket>();
        for (var ticket : tickets.lockForOrder(orderId)) {
            ticket.getItems().forEach(item -> ticketByItem.put(item.orderItemId(), ticket));
        }
        return ticketByItem;
    }

    private UUID requireOrderId(UUID id) {
        return amendments.findOrderId(id).orElseThrow(() ->
                new ResponseStatusException(HttpStatus.NOT_FOUND, "Die Korrektur wurde nicht gefunden."));
    }

    private OrderAmendment requirePending(UUID id) {
        var amendment = amendments.findById(id).orElseThrow();
        if (amendment.status != Status.PENDING) {
            throw conflict("Die Korrektur ist schon abgeschlossen.");
        }
        return amendment;
    }

    private static void requireVersion(OrderAmendment amendment, long version) {
        if (amendment.version != version) {
            throw conflict("Die Korrektur wurde inzwischen geändert. Bitte aktualisieren und erneut prüfen.");
        }
    }

    private void requireOpenTable(CustomerOrder order) {
        if (openTables.findAll().stream().noneMatch(table -> table.sessionId().equals(order.sessionId))) {
            throw conflict("Der Tisch ist nicht mehr geöffnet.");
        }
    }

    private static ResponseStatusException conflict(String message) {
        return new ResponseStatusException(HttpStatus.CONFLICT, message);
    }

    private static ResponseStatusException invalid(String message) {
        return new ResponseStatusException(HttpStatus.UNPROCESSABLE_ENTITY, message);
    }
}
