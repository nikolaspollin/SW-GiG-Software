package de.oth.swgigbackend.cart;

import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import org.springframework.data.domain.Pageable;
import org.springframework.data.web.PageableDefault;
import org.springframework.data.web.PagedModel;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;
import java.util.UUID;

/**
 * Lets service staff find a table and manage its draft order.
 * Deliberately not below /order-drafts: those routes are open to guests without a staff login (US41).
 */
@RestController
@RequestMapping("/service")
@PreAuthorize("hasAnyRole('SERVICE', 'MANAGER')")
public class ServiceDraftController {
    private final ServiceDraftService service;

    public ServiceDraftController(ServiceDraftService service) {
        this.service = service;
    }

    @ModelAttribute
    void disableCaching(HttpServletResponse response) {
        response.setHeader(HttpHeaders.CACHE_CONTROL, "no-store");
    }

    // from (inclusive) and until (exclusive) refer to the last change of the draft.
    @GetMapping("/tables")
    public PagedModel<ServiceDraftDtos.TableView> getTables(
            @RequestParam(defaultValue = "") String tableName,
            @RequestParam(defaultValue = "false") boolean withDraft,
            @RequestParam(required = false) Instant from,
            @RequestParam(required = false) Instant until,
            @PageableDefault(size = 20, sort = "tableName") Pageable pageable) {
        return new PagedModel<>(service.searchTables(tableName, withDraft, from, until, pageable));
    }

    @GetMapping("/tables/{sessionId}/draft")
    public ServiceDraftDtos.TableDraftView getDraft(@PathVariable UUID sessionId) {
        return service.getDraft(sessionId);
    }

    @PostMapping("/tables/{sessionId}/draft/items")
    @ResponseStatus(HttpStatus.CREATED)
    public ServiceDraftDtos.TableDraftView addItem(@PathVariable UUID sessionId,
                                                   @Valid @RequestBody CartDtos.ItemInput input) {
        return service.addItem(sessionId, input);
    }

    @PutMapping("/tables/{sessionId}/draft/items/{itemId}")
    public ServiceDraftDtos.TableDraftView updateItem(@PathVariable UUID sessionId, @PathVariable UUID itemId,
                                                      @Valid @RequestBody CartDtos.ItemInput input) {
        return service.updateItem(sessionId, itemId, input);
    }

    @DeleteMapping("/tables/{sessionId}/draft/items/{itemId}")
    public ServiceDraftDtos.TableDraftView removeItem(@PathVariable UUID sessionId, @PathVariable UUID itemId) {
        return service.removeItem(sessionId, itemId);
    }

    @GetMapping("/products")
    public PagedModel<CartCatalog.Product> getProducts(@RequestParam(defaultValue = "") String name,
                                                       @PageableDefault(size = 10) Pageable pageable) {
        return new PagedModel<>(service.searchProducts(name, pageable));
    }

    @GetMapping("/products/{productId}")
    public CartCatalog.Product getProduct(@PathVariable UUID productId) {
        return service.getProduct(productId);
    }
}
