package de.oth.swgigbackend.preparation.api;

import de.oth.swgigbackend.preparation.application.PreparationTicketService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import java.util.UUID;

@RestController
@RequestMapping("/preparation-tickets")
public class PreparationTicketController {
    public record ReassignmentRequest(@NotNull UUID stationId) {}

    private final PreparationTicketService tickets;

    public PreparationTicketController(PreparationTicketService tickets) {
        this.tickets = tickets;
    }

    @PutMapping("/{id}/station")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void reassign(@PathVariable UUID id, @Valid @RequestBody ReassignmentRequest request,
                         HttpServletRequest currentUser) {
        var manager = currentUser.getUserPrincipal();
        if (manager == null || !currentUser.isUserInRole("MANAGER")) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN,
                    "Nur die Leitung darf einen Auftrag umhängen.");
        }
        tickets.reassign(id, request.stationId(), manager.getName());
    }

    @ExceptionHandler(ResponseStatusException.class)
    ProblemDetail handleStatus(ResponseStatusException exception) {
        return exception.getBody();
    }
}
