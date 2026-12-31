package de.oth.swgigbackend.allergen.api;

import de.oth.swgigbackend.allergen.domain.Allergen;

import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;

public record AllergenResponse(UUID id, String name) {
    public static AllergenResponse from(Allergen allergen) {
        return new AllergenResponse(allergen.getId(), allergen.getName());
    }

    public static List<AllergenResponse> fromAll(Collection<Allergen> allergens) {
        return allergens.stream()
                .map(AllergenResponse::from)
                .sorted(Comparator.comparing(AllergenResponse::name, String.CASE_INSENSITIVE_ORDER)
                        .thenComparing(AllergenResponse::id))
                .toList();
    }
}
