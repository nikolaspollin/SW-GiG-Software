package de.oth.swgigbackend.preparation.api;

import de.oth.swgigbackend.preparation.domain.PreparationItem;
import de.oth.swgigbackend.preparation.domain.PreparationTicket;
import de.oth.swgigbackend.preparation.domain.PreparationTicket.Status;
import de.oth.swgigbackend.preparation.domain.Shortage;
import org.springframework.data.web.PagedModel;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

public record PreparationTicketResponse(UUID id, UUID orderId, UUID stationId, String stationName, String tableName,
                                        Instant submittedAt, Long openMinutes, Status status, boolean urgent,
                                        String cancellationReason, List<PreparationItem> items, Shortage.View shortage) {
    public record OpenQueue(PreparationStationResponse station, boolean canChangeAvailability,
                            List<PreparationTicketResponse> content, PagedModel.PageMetadata page) {}

    public static PreparationTicketResponse from(PreparationTicket ticket) {
        var submittedAt = ticket.getSubmittedAt();
        Long openMinutes = submittedAt != null && PreparationTicket.OPEN_STATUSES.contains(ticket.getStatus())
                ? Math.max(0, Duration.between(submittedAt, Instant.now()).toMinutes()) : null;
        return new PreparationTicketResponse(ticket.getId(), ticket.getOrderId(), ticket.getStation().getId(),
                ticket.getStation().getName(), ticket.getTableName(), submittedAt, openMinutes, ticket.getStatus(),
                ticket.isUrgent(), ticket.getCancellationReason(), ticket.getItems(),
                ticket.getShortage() == null ? null : ticket.getShortage().view());
    }
}
