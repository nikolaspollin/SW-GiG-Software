package de.oth.swgigbackend.allergen.application;

import de.oth.swgigbackend.allergen.api.AllergenRequest;
import de.oth.swgigbackend.allergen.api.AllergenResponse;
import de.oth.swgigbackend.allergen.domain.Allergen;
import de.oth.swgigbackend.allergen.persistence.AllergenRepository;
import de.oth.swgigbackend.product.persistence.ProductRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.UUID;

/** Manages the allergen catalogue and protects labels already assigned to products. */
@Service
public class AllergenService {
    private final AllergenRepository allergenRepository;
    private final ProductRepository productRepository;

    public AllergenService(AllergenRepository allergenRepository, ProductRepository productRepository) {
        this.allergenRepository = allergenRepository;
        this.productRepository = productRepository;
    }

    @Transactional(readOnly = true)
    public List<AllergenResponse> getAllergens() {
        return AllergenResponse.fromAll(allergenRepository.findAll());
    }

    @Transactional(readOnly = true)
    public AllergenResponse getAllergen(UUID id) {
        return AllergenResponse.from(allergenRepository.findById(id).orElseThrow(AllergenNotFoundException::new));
    }

    @Transactional
    public AllergenResponse createAllergen(AllergenRequest request) {
        return AllergenResponse.from(allergenRepository.save(new Allergen(request.name())));
    }

    @Transactional
    public AllergenResponse updateAllergen(UUID id, AllergenRequest request) {
        var allergen = requireAllergenForUpdate(id);
        allergen.setName(request.name());
        return AllergenResponse.from(allergen);
    }

    @Transactional
    public void deleteAllergen(UUID id) {
        var allergen = requireAllergenForUpdate(id);
        // Only delete the allergen if no product uses it.
        if (productRepository.existsByAllergensId(id))
            throw new AllergenInUseException();

        allergenRepository.delete(allergen);
    }

    private Allergen requireAllergenForUpdate(UUID id) {
        return allergenRepository.findByIdForUpdate(id).orElseThrow(AllergenNotFoundException::new);
    }
}
