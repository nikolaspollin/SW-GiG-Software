package de.oth.swgigbackend.preparation.application;

import de.oth.swgigbackend.preparation.application.PreparationTicketService.TicketReady;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.event.TransactionalEventListener;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.concurrent.CompletionException;

@Service
public class ProductionNotificationService {
    private static final Logger log = LoggerFactory.getLogger(ProductionNotificationService.class);
    private final HttpClient client = HttpClient.newHttpClient();
    private final String url;
    private final String token;

    public ProductionNotificationService(@Value("${gig.ntfy.url:}") String url,
                                         @Value("${gig.ntfy.token:}") String token) {
        this.url = url;
        this.token = token;
    }

    @TransactionalEventListener
    public void notifyService(TicketReady ticket) {
        if (url.isBlank()) return;

        var table = ticket.tableName();
        if (!table.matches("(?i)tisch\\b.*")) table = "Tisch " + table;
        var message = "%s · %s – servierbereit\nBestellung %s".formatted(
                table, ticket.stationName(), ticket.orderId());
        try {
            var request = HttpRequest.newBuilder(URI.create(url))
                    .timeout(Duration.ofSeconds(3))
                    .header("Content-Type", "text/plain; charset=utf-8")
                    .POST(HttpRequest.BodyPublishers.ofString(message));
            if (!token.isBlank()) request.header("Authorization", "Bearer " + token);

            client.sendAsync(request.build(), HttpResponse.BodyHandlers.discarding())
                    .whenComplete((response, error) -> {
                        if (error != null) {
                            var cause = error instanceof CompletionException && error.getCause() != null
                                    ? error.getCause() : error;
                            log.warn("Ready notification failed for ticket {}: {}", ticket.ticketId(),
                                    cause.getClass().getSimpleName());
                        } else if (response.statusCode() / 100 != 2) {
                            log.warn("Ready notification failed for ticket {}: HTTP {}", ticket.ticketId(),
                                    response.statusCode());
                        }
                    });
        } catch (IllegalArgumentException ex) {
            log.warn("Invalid notification configuration for ticket {}", ticket.ticketId());
        }
    }
}
