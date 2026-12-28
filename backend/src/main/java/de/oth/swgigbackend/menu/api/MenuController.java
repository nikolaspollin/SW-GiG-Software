package de.oth.swgigbackend.menu.api;

import de.oth.swgigbackend.menu.api.dto.MenuCategoryRequest;
import de.oth.swgigbackend.menu.api.dto.MenuCategoryResponse;
import de.oth.swgigbackend.menu.api.dto.MenuCategoryUpdateRequest;
import de.oth.swgigbackend.menu.api.dto.MenuRequest;
import de.oth.swgigbackend.menu.api.dto.MenuResponse;
import de.oth.swgigbackend.menu.application.MenuCategoryService;
import de.oth.swgigbackend.menu.application.MenuService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;

import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/menus")
@PreAuthorize("hasRole('MANAGER')")
public class MenuController {

    private final MenuService menuService;
    private final MenuCategoryService menuCategoryService;

    public MenuController(MenuService menuService, MenuCategoryService menuCategoryService) {
        this.menuService = menuService;
        this.menuCategoryService = menuCategoryService;
    }

    @GetMapping
    @PreAuthorize("isAuthenticated()")
    public List<MenuResponse> getMenus() {
        return menuService.getMenus();
    }

    @GetMapping("/{menuId}")
    @PreAuthorize("isAuthenticated()")
    public MenuResponse getMenu(@PathVariable UUID menuId) {
        return menuService.getMenu(menuId);
    }

    @PostMapping
    public MenuResponse createMenu(@Valid @RequestBody MenuRequest request) {
        return menuService.createMenu(request);
    }

    @PutMapping("/{menuId}")
    public MenuResponse updateMenu(@PathVariable UUID menuId,
                                   @Valid @RequestBody MenuRequest request) {
        return menuService.updateMenu(menuId, request);
    }

    @DeleteMapping("/{menuId}")
    public ResponseEntity<Void> deleteMenu(@PathVariable UUID menuId) {
        menuService.deleteMenu(menuId);

        return ResponseEntity.status(HttpStatus.NO_CONTENT).build();
    }

    @GetMapping("/{menuId}/categories")
    @PreAuthorize("isAuthenticated()")
    public List<MenuCategoryResponse> getMenuCategories(@PathVariable UUID menuId) {
        return menuCategoryService.getMenuCategories(menuId);
    }

    @PostMapping("/{menuId}/categories")
    @ResponseStatus(HttpStatus.CREATED)
    public List<MenuCategoryResponse> addMenuCategories(
            @PathVariable UUID menuId,
            @RequestBody @NotEmpty List<@NotNull @Valid MenuCategoryRequest> requests) {
        return menuCategoryService.addMenuCategories(menuId, requests);
    }

    @PutMapping("/{menuId}/categories/{assignmentId}")
    public MenuCategoryResponse updateMenuCategory(@PathVariable UUID menuId, @PathVariable UUID assignmentId,
                                                   @Valid @RequestBody MenuCategoryUpdateRequest request) {
        return menuCategoryService.updateMenuCategory(menuId, assignmentId, request);
    }

    @DeleteMapping("/{menuId}/categories/{assignmentId}")
    public ResponseEntity<Void> deleteMenuCategory(@PathVariable UUID menuId, @PathVariable UUID assignmentId) {
        menuCategoryService.deleteMenuCategory(menuId, assignmentId);

        return ResponseEntity.status(HttpStatus.NO_CONTENT).build();
    }
}
