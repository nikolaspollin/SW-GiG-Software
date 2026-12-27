package de.oth.swgigbackend.preparation.application;

import de.oth.swgigbackend.preparation.application.BatchAdvisor.Candidate;
import de.oth.swgigbackend.preparation.application.BatchAdvisor.Options;
import de.oth.swgigbackend.preparation.domain.PreparationBatch;
import de.oth.swgigbackend.preparation.domain.PreparationBatch.Change;
import de.oth.swgigbackend.preparation.domain.PreparationBatch.Item;
import de.oth.swgigbackend.preparation.domain.PreparationBatch.Status;
import de.oth.swgigbackend.preparation.domain.PreparationStation;
import de.oth.swgigbackend.preparation.domain.PreparationTicket;
import de.oth.swgigbackend.preparation.persistence.PreparationBatchRepository;
import de.oth.swgigbackend.preparation.persistence.PreparationStationRepository;
import de.oth.swgigbackend.preparation.persistence.PreparationTicketRepository;
import de.oth.swgigbackend.security.StaffUserDetails;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;
import org.springframework.web.server.ResponseStatusException;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

@Service
public class PreparationBatchService {
    public record View(UUID id, long version, Status status, UUID productId, String productName,
                       List<Item> items, Change lastChange) {
        static View from(PreparationBatch b) {
            return new View(b.getId(), b.getVersion(), b.getStatus(), b.getProductId(), b.getProductName(),
                    b.getItems(), b.getLastChange());
        }
    }

    private final PreparationStationRepository stations;
    private final PreparationTicketRepository tickets;
    private final PreparationBatchRepository batches;

    public PreparationBatchService(PreparationStationRepository stations, PreparationTicketRepository tickets,
                                   PreparationBatchRepository batches) {
        this.stations = stations;
        this.tickets = tickets;
        this.batches = batches;
    }

    @Transactional(readOnly = true)
    public Page<View> search(UUID stationId, StaffUserDetails user, Status status, String product, Pageable page) {
        station(stationId, user);
        return batches.search(stationId, status, product.strip(), page).map(View::from);
    }

    @Transactional(readOnly = true)
    public Options options(UUID stationId, StaffUserDetails user) {
        var station = station(stationId, user);
        var available = available(stationId);
        var counts = available.stream().collect(Collectors.groupingBy(Candidate::productId, Collectors.counting()));
        return new Options(station.getCapacity(), available.stream().filter(c -> counts.get(c.productId()) > 1).toList());
    }

    @Transactional(readOnly = true)
    public List<Item> choices(UUID stationId, StaffUserDetails user, UUID id, long version) {
        station(stationId, user);
        return choices(require(stationId, id, version, Status.DRAFT));
    }

    private List<Item> choices(PreparationBatch draft) {
        return available(draft.getStationId()).stream().filter(c -> c.productId().equals(draft.getProductId()))
                .map(Candidate::item).toList();
    }

    @Transactional
    public View create(UUID stationId, StaffUserDetails user, List<Candidate> selection) {
        var station = station(stationId, user);
        var product = selection.getFirst();
        var items = selection.stream().map(Candidate::item).toList();
        checkSelection(station, product.productId(), items);
        var draft = new PreparationBatch(stationId, product.productId(), product.productName(), items,
                change(user, "Vorgeschlagen"));
        return View.from(batches.saveAndFlush(draft));
    }

    @Transactional
    public void edit(UUID stationId, StaffUserDetails user, UUID id, long version, Set<UUID> itemIds) {
        var station = station(stationId, user);
        var draft = require(stationId, id, version, Status.DRAFT);
        var items = choices(draft).stream().filter(i -> itemIds.contains(i.itemId())).toList();
        if (items.size() != itemIds.size() || items.size() < 2 || items.size() > station.getCapacity()) throw conflict();
        draft.edit(items, change(user, "Bearbeitet"));
    }

    @Transactional
    public void discard(UUID stationId, StaffUserDetails user, UUID id, long version) {
        station(stationId, user);
        require(stationId, id, version, Status.DRAFT).discard(change(user, "Verworfen"));
    }

    @Transactional
    public void approve(UUID stationId, StaffUserDetails user, UUID id, long version) {
        var station = station(stationId, user);
        var draft = require(stationId, id, version, Status.DRAFT);
        checkSelection(station, draft.getProductId(), draft.getItems());
        draft.approve(change(user, "Freigegeben"));
    }

    @Transactional
    public void remove(UUID stationId, StaffUserDetails user, UUID id, long version, UUID itemId) {
        station(stationId, user);
        var plan = require(stationId, id, version, Status.APPROVED);
        var item = plan.getItems().stream().filter(i -> i.itemId().equals(itemId)).findFirst()
                .orElseThrow(PreparationBatchService::conflict);
        var ticket = tickets.findByIdForUpdate(item.ticketId()).orElseThrow(PreparationBatchService::conflict);
        if (!waitingAt(ticket, stationId)) throw conflict();
        plan.remove(item, change(user, "Entfernt · " + item.tableName()));
    }

    private List<Candidate> available(UUID stationId) {
        var waiting = tickets.search(stationId, Set.of(PreparationTicket.Status.QUEUED), "", null, null,
                Pageable.unpaged()).getContent();
        return candidates(stationId, waiting);
    }

    // Recheck the exact quantities under lock after the AI request and before approval.
    private void checkSelection(PreparationStation station, UUID product, List<Item> items) {
        var locked = tickets.findAllByIdForUpdate(items.stream().map(Item::ticketId).toList());
        var available = candidates(station.getId(), locked).stream()
                .filter(c -> c.productId().equals(product)).map(Candidate::item).collect(Collectors.toSet());
        if (items.size() < 2 || items.size() > station.getCapacity() || !available.containsAll(items)) {
            throw conflict();
        }
    }

    private List<Candidate> candidates(UUID stationId, List<PreparationTicket> queue) {
        var result = new ArrayList<Candidate>();
        for (var ticket : queue) {
            if (!waitingAt(ticket, stationId)) continue;
            for (var item : ticket.getItems()) {
                if (StringUtils.hasText(item.note()) || StringUtils.hasText(item.extras())) continue;
                var entry = new Item(ticket.getId(), item.orderItemId(), item.quantity(), ticket.getTableName());
                long minutes = ticket.getSubmittedAt() == null ? 0
                        : Math.max(0, Duration.between(ticket.getSubmittedAt(), Instant.now()).toMinutes());
                result.add(new Candidate(entry, item.productId(), item.productName(), minutes, ticket.isUrgent()));
            }
        }
        if (!result.isEmpty()) {
            var approved = batches.approvedItems(stationId, result.stream().map(c -> c.item().itemId()).toList());
            result.removeIf(c -> approved.contains(c.item().itemId()));
        }
        return result;
    }

    private boolean waitingAt(PreparationTicket ticket, UUID stationId) {
        return ticket.getStation().getId().equals(stationId) && ticket.getStatus() == PreparationTicket.Status.QUEUED;
    }

    private PreparationStation station(UUID id, StaffUserDetails user) {
        var station = stations.findById(id).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
        if (!station.isActive() || user == null || !(user.getRoles().contains("MANAGER")
                || user.getRoles().contains(station.getType().name()))) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Keine Berechtigung für diese Station.");
        }
        return station;
    }

    private PreparationBatch require(UUID stationId, UUID id, long version, Status status) {
        var batch = batches.findById(id).filter(b -> b.getStationId().equals(stationId))
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
        if (batch.getVersion() != version || batch.getStatus() != status) throw conflict();
        return batch;
    }

    private Change change(StaffUserDetails user, String action) {
        return new Change(user.getId(), user.getName(), Instant.now(), action);
    }

    private static ResponseStatusException conflict() {
        return new ResponseStatusException(HttpStatus.CONFLICT,
                "Die Gruppe passt nicht mehr zu den wartenden Aufträgen. Bitte aktualisieren.");
    }
}
