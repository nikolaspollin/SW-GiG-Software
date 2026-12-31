package de.oth.swgigbackend.preparation.application;

import de.oth.swgigbackend.order.AmendmentDtos.ChangeInput;
import de.oth.swgigbackend.order.AmendmentDtos.CreateInput;
import de.oth.swgigbackend.order.AmendmentService;
import de.oth.swgigbackend.preparation.domain.PreparationTicket;
import de.oth.swgigbackend.preparation.domain.Shortage;
import de.oth.swgigbackend.preparation.persistence.ShortageRepository;
import de.oth.swgigbackend.security.StaffUserDetails;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.util.Map;
import java.util.Set;
import java.util.UUID;

@Service
@Transactional
public class ShortageService {
    private final ShortageRepository shortages;
    private final PreparationTicketService tickets;
    private final AmendmentService amendments;

    public ShortageService(ShortageRepository shortages, PreparationTicketService tickets, AmendmentService amendments) {
        this.shortages = shortages;
        this.tickets = tickets;
        this.amendments = amendments;
    }

    @Transactional(readOnly = true)
    public Page<Shortage.View> search(String tableName, Shortage.Status status, Pageable page) {
        return shortages.search(tableName.strip(), status, page).map(Shortage::view);
    }

    public Shortage.View report(UUID ticketId, StaffUserDetails user, String reason, Set<UUID> itemIds) {
        var ticket = tickets.lockAssigned(ticketId, user);
        var report = new Shortage(ticket, reason, itemIds, user.getName());
        ticket.hold(report);
        return shortages.saveAndFlush(report).view();
    }

    public void edit(UUID ticketId, UUID id, long version, StaffUserDetails user, String reason, Set<UUID> itemIds) {
        var ticket = tickets.lockAssigned(ticketId, user);
        current(ticket, id, version).edit(ticket, reason, itemIds);
    }

    public void withdraw(UUID ticketId, UUID id, long version, StaffUserDetails user) {
        var ticket = tickets.lockAssigned(ticketId, user);
        current(ticket, id, version).withdraw(user.getName());
        ticket.release();
    }

    public void decide(UUID id, long version, Map<UUID, Integer> remaining, String actor) {
        var orderId = shortages.findOrderId(id).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
        // Lock in the same order as F11 before reading the report or changing quantities.
        var ticket = tickets.lockForOrder(orderId).stream()
                .filter(t -> t.getShortage() != null && t.getShortage().getId().equals(id))
                .findFirst().orElseThrow(ShortageService::stale);
        var report = current(ticket, id, version);
        var changes = report.resolve(remaining, actor).stream()
                .map(i -> new ChangeInput(i.itemId(), i.remaining(), null)).toList();
        ticket.release();
        if (!changes.isEmpty()) {
            amendments.create(orderId, actor, new CreateInput(report.getReason(), changes));
        }
    }

    private static Shortage current(PreparationTicket ticket, UUID id, long version) {
        var report = ticket.getShortage();
        if (report == null || !report.getId().equals(id) || report.getVersion() != version) throw stale();
        return report;
    }

    private static ResponseStatusException stale() {
        return new ResponseStatusException(HttpStatus.CONFLICT, "Die Meldung wurde geändert oder bereits geklärt.");
    }
}
