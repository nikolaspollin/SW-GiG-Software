package de.oth.swgigbackend.dining.api;

import de.oth.swgigbackend.dining.application.TableAccessTokenService;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.data.web.PagedModel;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.support.ServletUriComponentsBuilder;

import java.util.UUID;

/** REST API for managers to search, rotate and revoke the QR access tokens of the dining sessions. */
@RestController
@PreAuthorize("hasRole('MANAGER')")
public class TableAccessTokenController {
    private final TableAccessTokenService tokenService;

    public TableAccessTokenController(TableAccessTokenService tokenService) {
        this.tokenService = tokenService;
    }

    @GetMapping("/access-tokens")
    public PagedModel<AccessTokenResponse> search(
            @RequestParam(required = false) UUID roomId,
            @RequestParam(required = false) UUID tableId,
            @RequestParam(required = false) UUID sessionId,
            @RequestParam(required = false) Boolean active,
            @RequestParam(defaultValue = "0") @Min(0) int page,
            @RequestParam(defaultValue = "20") @Min(1) @Max(50) int size) {
        var sort = Sort.by(Sort.Order.desc("createdAt"), Sort.Order.asc("id"));
        return new PagedModel<>(tokenService.search(roomId, tableId, sessionId, active, PageRequest.of(page, size, sort)));
    }

    @GetMapping("/access-tokens/{id}")
    public AccessTokenResponse getToken(@PathVariable UUID id) {
        return tokenService.getToken(id);
    }

    @PostMapping("/access-tokens/{id}/rotation")
    public ResponseEntity<AccessTokenResponse> rotate(@PathVariable UUID id) {
        return created(tokenService.rotate(id));
    }

    @DeleteMapping("/access-tokens/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void revoke(@PathVariable UUID id) {
        tokenService.revoke(id);
    }

    // The service staff shows the code to the guests, so this one image is open to them too.
    // The image contains the secret link, so no browser or proxy may keep a copy.
    @PreAuthorize("hasAnyRole('SERVICE', 'MANAGER')")
    @GetMapping(value = "/access-tokens/{id}/qr", produces = MediaType.IMAGE_PNG_VALUE)
    public ResponseEntity<byte[]> qrCode(@PathVariable UUID id) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(tokenService.qrCode(id));
    }

    /** 201 with the address of a new token; the session controller uses it as well. */
    static ResponseEntity<AccessTokenResponse> created(AccessTokenResponse token) {
        var location = ServletUriComponentsBuilder.fromCurrentContextPath().path("/access-tokens/{id}")
                .buildAndExpand(token.id()).toUri();
        return ResponseEntity.created(location).body(token);
    }
}
