package de.oth.swgigbackend.menu.api;

import de.oth.swgigbackend.menu.api.dto.GuestMenuResponse;
import de.oth.swgigbackend.menu.application.GuestMenuService;
import org.springframework.data.domain.Pageable;
import org.springframework.data.web.PageableDefault;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.Set;
import java.util.UUID;

/** Exposes the current menu to guests without a staff login. */
@RestController
@RequestMapping("/guest/menu")
public class GuestMenuController {
    private final GuestMenuService guestMenuService;

    public GuestMenuController(GuestMenuService guestMenuService) {
        this.guestMenuService = guestMenuService;
    }

    @GetMapping
    @PreAuthorize("permitAll()")
    public GuestMenuResponse getCurrentMenu(@PageableDefault(size = 4) Pageable pageable,
                                            @RequestParam(required = false) UUID expectedMenuId,
                                            @RequestParam(required = false) Set<UUID> excludedAllergenIds) {
        return guestMenuService.getCurrentMenu(pageable, expectedMenuId,
                excludedAllergenIds == null ? Set.of() : excludedAllergenIds);
    }
}
