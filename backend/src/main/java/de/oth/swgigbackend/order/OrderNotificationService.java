package de.oth.swgigbackend.order;

import de.oth.swgigbackend.email.EmailClient;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.event.TransactionalEventListener;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClientResponseException;

import java.math.BigDecimal;
import java.text.NumberFormat;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Currency;
import java.util.Locale;

/** Confirms orders by email and records whether that worked. */
@Service
public class OrderNotificationService {
    private static final Logger log = LoggerFactory.getLogger(OrderNotificationService.class);
    private static final DateTimeFormatter TIME = DateTimeFormatter
            .ofPattern("dd.MM.yyyy, HH:mm 'Uhr'", Locale.GERMANY).withZone(ZoneId.of("Europe/Berlin"));

    private final OrderReceiptRepository receipts;
    private final EmailClient emailClient;
    private final ApplicationEventPublisher events;

    public OrderNotificationService(OrderReceiptRepository receipts, EmailClient emailClient,
                                    ApplicationEventPublisher events) {
        this.receipts = receipts;
        this.emailClient = emailClient;
        this.events = events;
    }

    record ConfirmationRequested(OrderDtos.OrderView order, String email) {}

    // Saved together with the order. The email itself is only sent once the order is stored.
    @Transactional(propagation = Propagation.MANDATORY)
    public void requestConfirmation(OrderDtos.OrderView order, String email) {
        receipts.save(new OrderReceipt(order.id(), email));
        events.publishEvent(new ConfirmationRequested(order, email));
    }

    // Runs on its own thread after the commit: a slow or failing email service
    // neither delays the order nor cancels it.
    @Async
    @TransactionalEventListener
    void sendConfirmation(ConfirmationRequested request) {
        var order = request.order();
        String failure = null;
        try {
            emailClient.send(request.email(), "Bestellbestätigung – " + order.tableName(), text(order));
        } catch (RuntimeException exception) {
            failure = reason(exception);
            log.warn("Confirmation failed for order {}: {}", order.id(), failure);
        }

        var receipt = receipts.findById(order.id()).orElse(null);
        if (receipt != null) {
            receipt.finish(failure);
            receipts.save(receipt);
        }
    }

    // Never the full message: responses of the email service can repeat the guest's address.
    private static String reason(RuntimeException exception) {
        return switch (exception) {
            case EmailClient.NotConfiguredException _ -> "Not configured";
            case RestClientResponseException response -> "HTTP " + response.getStatusCode().value();
            case ResourceAccessException access when access.getCause() != null ->
                    access.getCause().getClass().getSimpleName();
            default -> exception.getClass().getSimpleName();
        };
    }

    private static String text(OrderDtos.OrderView order) {
        var text = new StringBuilder("Vielen Dank für Ihre Bestellung!\n\n")
                .append(order.tableName()).append(", ").append(TIME.format(order.submittedAt())).append('\n')
                .append("Bestellung ").append(order.id()).append("\n\n");
        for (var item : order.items()) {
            text.append(item.quantity()).append(" × ").append(item.name()).append(" – ")
                    .append(money(item.total(), order.currency())).append('\n');
            for (var extra : item.extras()) {
                text.append("  ").append(extra.quantity()).append(" × ").append(extra.name())
                        .append(" pro Portion\n");
            }
            if (!item.note().isEmpty()) {
                text.append("  Notiz: ").append(item.note()).append('\n');
            }
        }
        return text.append("\nSumme: ").append(money(order.total(), order.currency()))
                .append("\n\nDiese Bestätigung ist keine Rechnung.\n").toString();
    }

    private static String money(BigDecimal amount, String currency) {
        var format = NumberFormat.getCurrencyInstance(Locale.GERMANY);
        format.setCurrency(Currency.getInstance(currency));
        return format.format(amount);
    }
}
