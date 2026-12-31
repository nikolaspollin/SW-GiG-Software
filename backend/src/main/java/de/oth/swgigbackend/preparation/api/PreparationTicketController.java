package de.oth.swgigbackend.preparation.api;

import de.oth.swgigbackend.preparation.application.PreparationTicketService;
import de.oth.swgigbackend.preparation.domain.PreparationStation.Type;
import de.oth.swgigbackend.preparation.domain.PreparationTicket;
import de.oth.swgigbackend.preparation.domain.PreparationTicket.Status;
import de.oth.swgigbackend.security.StaffUserDetails;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.web.PagedModel;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import java.time.Instant;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/** Staff work on submitted tickets. Only checkout can create them. */
@RestController
@RequestMapping("/preparation-tickets")
@PreAuthorize("isAuthenticated()")
public class PreparationTicketController {
    public record QueueStation(UUID id, String name, Type type, boolean active, boolean acceptingOrders,
                               boolean canPrepare, boolean assigned) {}
    public record QueueAccess(List<QueueStation> stations, boolean manager, boolean service) {}
    public record StatusRequest(@NotNull Status status) {}
    public record OrderProgress(PreparationTicketService.OrderStatus status) {}
    public record PriorityRequest(@NotNull Boolean urgent, @Size(max = 500) String reason) {}
    public record CancellationRequest(@NotBlank @Size(max = 500) String reason) {}
    public record ReassignmentRequest(@NotNull UUID stationId) {}

    private final PreparationTicketService tickets;

    public PreparationTicketController(PreparationTicketService tickets) {
        this.tickets = tickets;
    }

    @GetMapping("/stations")
    public QueueAccess stations(HttpServletRequest user, @AuthenticationPrincipal StaffUserDetails staff) {
        var types = stationTypes(user);
        boolean manager = user.isUserInRole("MANAGER");
        boolean service = user.isUserInRole("SERVICE");
        if (types.isEmpty() && !manager && !service) throw forbidden();
        var assigned = tickets.assignedStationIds(staff);
        var stations = tickets.listStations(manager ? EnumSet.allOf(Type.class) : types).stream()
                .map(s -> new QueueStation(s.getId(), s.getName(), s.getType(), s.isActive(),
                        s.isAcceptingOrders(), types.contains(s.getType()), assigned.contains(s.getId()))).toList();
        return new QueueAccess(stations, manager, service);
    }

    @GetMapping("/open")
    public PreparationTicketResponse.OpenQueue open(@RequestParam UUID stationId, HttpServletRequest user,
                                                     @AuthenticationPrincipal StaffUserDetails staff) {
        return tickets.open(stationId, readableTypes(user), staff);
    }

    @GetMapping
    public PagedModel<PreparationTicketResponse> search(
            @RequestParam UUID stationId,
            @RequestParam(required = false) Set<Status> status,
            @RequestParam(defaultValue = "") @Size(max = 120) String tableName,
            @RequestParam(required = false) Instant from,
            @RequestParam(required = false) Instant until,
            @RequestParam(defaultValue = "0") @Min(0) int page,
            @RequestParam(defaultValue = "20") @Min(1) @Max(50) int size,
            HttpServletRequest user) {
        var statuses = status == null ? EnumSet.allOf(Status.class) : status;
        return new PagedModel<>(tickets.search(stationId, readableTypes(user), statuses, tableName, from, until,
                PageRequest.of(page, size)));
    }

    @GetMapping("/ready")
    public PagedModel<PreparationTicketResponse> ready(
            @RequestParam(defaultValue = "") @Size(max = 120) String tableName,
            @RequestParam(defaultValue = "0") @Min(0) int page,
            @RequestParam(defaultValue = "20") @Min(1) @Max(50) int size, HttpServletRequest user) {
        requireService(user);
        return new PagedModel<>(tickets.ready(tableName, PageRequest.of(page, size)));
    }

    @GetMapping("/orders/{orderId}/status")
    public OrderProgress orderStatus(@PathVariable UUID orderId, HttpServletRequest user) {
        requireService(user);
        return new OrderProgress(tickets.orderStatus(orderId));
    }

    @PutMapping("/{id}/status")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void changeStatus(@PathVariable UUID id, @Valid @RequestBody StatusRequest request, HttpServletRequest user) {
        var types = stationTypes(user);
        if (request.status() == Status.DELIVERED) {
            requireService(user);
            types = EnumSet.allOf(Type.class);
        }
        tickets.changeStatus(id, types, request.status());
    }

    @PutMapping("/{id}/priority")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void changePriority(@PathVariable UUID id, @Valid @RequestBody PriorityRequest request,
                               HttpServletRequest user) {
        var types = readableTypes(user);
        if (user.isUserInRole("MANAGER") && (request.reason() == null || request.reason().isBlank())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Bitte die Prioritätsänderung begründen.");
        }
        tickets.changePriority(id, types, request.urgent(), request.reason(), user.getUserPrincipal().getName());
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void cancel(@PathVariable UUID id, @Valid @RequestBody CancellationRequest request, HttpServletRequest user) {
        tickets.cancel(id, stationTypes(user), request.reason());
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

    @ExceptionHandler(PreparationTicket.InvalidChange.class)
    ProblemDetail handleInvalidChange(PreparationTicket.InvalidChange exception) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.CONFLICT, exception.getMessage());
    }

    private static Set<Type> readableTypes(HttpServletRequest user) {
        var types = stationTypes(user);
        return user.isUserInRole("MANAGER") ? EnumSet.allOf(Type.class) : types;
    }

    private static Set<Type> stationTypes(HttpServletRequest user) {
        if (user.getUserPrincipal() == null) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Bitte als Mitarbeiter anmelden.");
        }
        var types = EnumSet.noneOf(Type.class);
        for (var type : Type.values()) {
            if (user.isUserInRole(type.name())) types.add(type);
        }
        return types;
    }

    private static void requireService(HttpServletRequest user) {
        if (user.getUserPrincipal() == null || !user.isUserInRole("SERVICE")) throw forbidden();
    }

    private static ResponseStatusException forbidden() {
        return new ResponseStatusException(HttpStatus.FORBIDDEN, "Keine Berechtigung für diese Aktion.");
    }
}
