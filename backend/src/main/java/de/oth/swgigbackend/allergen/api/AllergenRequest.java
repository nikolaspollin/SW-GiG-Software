package de.oth.swgigbackend.allergen.api;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record AllergenRequest(@NotBlank @Size(max = 100) String name) {}
