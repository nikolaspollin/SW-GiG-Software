package de.oth.swgigbackend.preparation.api;

import de.oth.swgigbackend.preparation.domain.PreparationItem;
import de.oth.swgigbackend.preparation.domain.PreparationTicket;
import de.oth.swgigbackend.preparation.domain.PreparationTicket.Status;
import org.springframework.data.web.PagedModel;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public record PreparationTicketResponse(UUID id, UUID orderId, UUID stationId, String stationName, String tableName,
                                        Instant submittedAt, Status status, boolean urgent,
                                        String cancellationReason, List<PreparationItem> items) {
    public record OpenQueue(PreparationStationResponse station, boolean canChangeAvailability,
                            List<PreparationTicketResponse> content, PagedModel.PageMetadata page) {}

    public static PreparationTicketResponse from(PreparationTicket ticket) {
        return new PreparationTicketResponse(ticket.getId(), ticket.getOrderId(), ticket.getStation().getId(),
                ticket.getStation().getName(), ticket.getTableName(), ticket.getSubmittedAt(), ticket.getStatus(),
                ticket.isUrgent(), ticket.getCancellationReason(), ticket.getItems());
    }
}
