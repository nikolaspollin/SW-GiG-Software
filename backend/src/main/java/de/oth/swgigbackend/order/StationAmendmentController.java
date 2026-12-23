package de.oth.swgigbackend.order;

import de.oth.swgigbackend.order.AmendmentDtos.StationAmendmentView;
import de.oth.swgigbackend.preparation.api.PreparationTicketController;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

/** Lets kitchen and bar decide on corrections of tickets they already started (US22). */
@RestController
@RequestMapping("/preparation-tickets")
public class StationAmendmentController {
    private final AmendmentService service;

    public StationAmendmentController(AmendmentService service) {
        this.service = service;
    }

    @GetMapping("/amendments")
    public List<StationAmendmentView> awaitingDecision(@RequestParam UUID stationId, HttpServletRequest user) {
        return service.awaitingDecision(stationId, PreparationTicketController.stationTypes(user));
    }

    @PostMapping("/{ticketId}/amendments/{id}/approval")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void approve(@PathVariable UUID ticketId, @PathVariable UUID id,
                        @Valid @RequestBody AmendmentDtos.ApprovalInput input, HttpServletRequest user) {
        var types = PreparationTicketController.stationTypes(user);
        service.approve(ticketId, id, types, user.getUserPrincipal().getName(), input.version());
    }

    @PostMapping("/{ticketId}/amendments/{id}/rejection")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void reject(@PathVariable UUID ticketId, @PathVariable UUID id,
                       @Valid @RequestBody AmendmentDtos.RejectionInput input, HttpServletRequest user) {
        var types = PreparationTicketController.stationTypes(user);
        service.reject(ticketId, id, types, user.getUserPrincipal().getName(), input);
    }
}
