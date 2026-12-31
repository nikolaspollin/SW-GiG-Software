package de.oth.swgigbackend.allergen.api;

import de.oth.swgigbackend.allergen.application.AllergenService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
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

import java.util.List;
import java.util.UUID;

/** Allows managers to maintain the labels available for product assignments. */
@RestController
@RequestMapping("/allergens")
@PreAuthorize("hasRole('MANAGER')")
public class AllergenController {
    private final AllergenService allergenService;

    public AllergenController(AllergenService allergenService) {
        this.allergenService = allergenService;
    }

    @GetMapping
    public List<AllergenResponse> getAllergens() {
        return allergenService.getAllergens();
    }

    @GetMapping("/{id}")
    public AllergenResponse getAllergen(@PathVariable UUID id) {
        return allergenService.getAllergen(id);
    }

    @PostMapping
    public AllergenResponse createAllergen(@Valid @RequestBody AllergenRequest request) {
        return allergenService.createAllergen(request);
    }

    @PutMapping("/{id}")
    public AllergenResponse updateAllergen(@PathVariable UUID id, @Valid @RequestBody AllergenRequest request) {
        return allergenService.updateAllergen(id, request);
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void deleteAllergen(@PathVariable UUID id) {
        allergenService.deleteAllergen(id);
    }
}
