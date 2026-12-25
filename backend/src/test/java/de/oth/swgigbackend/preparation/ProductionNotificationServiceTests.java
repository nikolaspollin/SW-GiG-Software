package de.oth.swgigbackend.preparation;

import com.sun.net.httpserver.HttpServer;
import de.oth.swgigbackend.preparation.application.PreparationTicketService.TicketReady;
import de.oth.swgigbackend.preparation.application.ProductionNotificationService;
import de.oth.swgigbackend.preparation.application.ProductionNotificationService.AmendmentDecided;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;

import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

@ExtendWith(OutputCaptureExtension.class)
class ProductionNotificationServiceTests {
    @Test
    void sendsReadyMessageAndLogsHttpAndConnectionFailures(CapturedOutput output) throws Exception {
        var server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        var authorization = new AtomicReference<String>();
        var message = new AtomicReference<String>();
        server.createContext("/ready", exchange -> {
            try (exchange) {
                authorization.set(exchange.getRequestHeaders().getFirst("Authorization"));
                message.set(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
                exchange.sendResponseHeaders(503, -1);
            }
        });
        var url = "http://127.0.0.1:" + server.getAddress().getPort() + "/ready";
        var service = new ProductionNotificationService(url, "test-token");
        var ticket = new TicketReady(UUID.randomUUID(), UUID.randomUUID(), "5", "Bar");
        server.start();
        try {
            service.notifyService(ticket);
            await().until(() -> output.getAll().contains(ticket.ticketId() + ": HTTP 503"));
            assertThat(authorization.get()).isEqualTo("Bearer test-token");
            assertThat(message.get()).isEqualTo("Tisch 5 · Bar – servierbereit\nBestellung " + ticket.orderId());

            var decision = new AmendmentDecided(UUID.randomUUID(), UUID.randomUUID(), "Tisch 5", "Bar", "Korrektur abgelehnt");
            service.notifyService(decision);
            await().until(() -> output.getAll().contains(decision.ticketId() + ": HTTP 503"));
            assertThat(message.get())
                    .isEqualTo("Tisch 5 · Bar – Korrektur abgelehnt\nBestellung " + decision.orderId());
        } finally {
            server.stop(0);
        }

        service.notifyService(ticket);
        await().until(() -> output.getAll().contains(ticket.ticketId() + ": ConnectException"));
    }
}
