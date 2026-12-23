package de.oth.swgigbackend.order;

import de.oth.swgigbackend.order.OrderDtos.ServiceOrderView;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

/**
 * Lets service staff order for a table and see all of its orders.
 * Deliberately not below /orders: those routes are open to guests without a staff login (US41).
 */
@RestController
@RequestMapping("/service/tables/{sessionId}/orders")
@PreAuthorize("hasAnyRole('SERVICE', 'MANAGER')")
public class ServiceOrderController {
    private final ServiceOrderService service;

    public ServiceOrderController(ServiceOrderService service) {
        this.service = service;
    }

    @ModelAttribute
    void disableCaching(HttpServletResponse response) {
        response.setHeader(HttpHeaders.CACHE_CONTROL, "no-store");
    }

    // 201 for a new order, 200 with the same order when a submission is retried.
    @PostMapping
    public ResponseEntity<ServiceOrderView> submit(@PathVariable UUID sessionId,
                                                   @Valid @RequestBody OrderDtos.ServiceSubmitInput input) {
        var submission = service.submit(sessionId, input);
        return ResponseEntity.status(submission.created() ? HttpStatus.CREATED : HttpStatus.OK)
                .body(submission.order());
    }

    @GetMapping
    public List<ServiceOrderView> getOrders(@PathVariable UUID sessionId) {
        return service.getOrders(sessionId);
    }
}
