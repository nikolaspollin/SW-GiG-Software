package de.oth.swgigbackend.preparation.application;

import de.oth.swgigbackend.ai.AiClient;
import de.oth.swgigbackend.preparation.domain.PreparationBatch.Item;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/** Lets the model select items of one product without sharing names, notes or order IDs. */
@Component
public class BatchAdvisor {
    public record Candidate(Item item, UUID productId, String productName, long minutes, boolean urgent) {}
    public record Options(int capacity, List<Candidate> candidates) {}

    private final AiClient ai;

    public BatchAdvisor(AiClient ai) {
        this.ai = ai;
    }

    public List<Candidate> suggest(Options options) {
        var candidates = options.candidates();
        if (options.capacity() < 2 || candidates.size() < 2) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "Für eine Gruppe braucht die Station mindestens zwei passende Positionen und eine Kapazität ab zwei.");
        }

        var rows = new StringBuilder();
        int row = 0;
        for (var c : candidates) {
            rows.append("Row %d: quantity %d, waiting %d min%s\n".formatted(
                    ++row, c.item().quantity(), c.minutes(), c.urgent() ? ", urgent" : ""));
        }
        try {
            var answer = ai.complete("""
                    Select 2 to %d rows of this product to prepare together. Prefer urgent rows, then the longest wait.
                    Reply ONLY with distinct row numbers separated by commas.
                    """.formatted(Math.min(options.capacity(), candidates.size())), rows.toString());
            var selected = new ArrayList<Candidate>();
            for (String token : answer.split(",", -1)) {
                if (selected.size() >= options.capacity()) throw unavailable();
                int index = Integer.parseInt(token.strip()) - 1;
                if (index < 0 || index >= candidates.size()) throw unavailable();
                var candidate = candidates.get(index);
                if (selected.contains(candidate) || !selected.isEmpty()
                        && !candidate.productId().equals(selected.getFirst().productId())) throw unavailable();
                selected.add(candidate);
            }
            if (selected.size() < 2) throw unavailable();
            return selected;
        } catch (AiClient.UnavailableException | NumberFormatException exception) {
            throw unavailable();
        }
    }

    private static ResponseStatusException unavailable() {
        return new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,
                "Kein passender KI-Vorschlag. Die Auftragsliste bleibt unverändert.");
    }
}
