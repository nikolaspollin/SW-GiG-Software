package de.oth.swgigbackend.order;

import de.oth.swgigbackend.cart.GuestSessionAccess;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.support.ServletUriComponentsBuilder;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/orders")
@PreAuthorize("permitAll()")
public class OrderController {
    private final OrderService orderService;

    public OrderController(OrderService orderService) {
        this.orderService = orderService;
    }

    // Orders belong to one table, so they must never end up in a shared cache.
    @ModelAttribute
    void disableCaching(HttpServletResponse response) {
        response.setHeader(HttpHeaders.CACHE_CONTROL, "no-store");
    }

    // 201 for a new order, 200 with the same order when a submission is retried.
    @PostMapping
    public ResponseEntity<OrderDtos.OrderView> submit(
            @RequestHeader(value = HttpHeaders.AUTHORIZATION, required = false) String authorization,
            @Valid @RequestBody OrderDtos.SubmitInput input) {
        var submission = orderService.submit(
                GuestSessionAccess.bearerToken(authorization), input.submissionKey(), input.cartVersion());
        var order = submission.order();
        if (!submission.created()) {
            return ResponseEntity.ok(order);
        }
        var location = ServletUriComponentsBuilder.fromCurrentRequest()
                .path("/{id}").buildAndExpand(order.id()).toUri();
        return ResponseEntity.created(location).body(order);
    }

    // All orders of the guest's table, including those taken by service staff.
    @GetMapping
    public List<OrderDtos.OrderView> getOrders(
            @RequestHeader(value = HttpHeaders.AUTHORIZATION, required = false) String authorization) {
        return orderService.getOrders(GuestSessionAccess.bearerToken(authorization));
    }

    @GetMapping("/{orderId}")
    public OrderDtos.OrderView getOrder(
            @RequestHeader(value = HttpHeaders.AUTHORIZATION, required = false) String authorization,
            @PathVariable UUID orderId) {
        return orderService.getOrder(GuestSessionAccess.bearerToken(authorization), orderId);
    }
}
