package de.oth.swgigbackend.product.application;

import de.oth.swgigbackend.email.EmailClient;
import de.oth.swgigbackend.staff.application.StaffService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

@Component
public class ProductSoldOutListener {
    private static final Logger log = LoggerFactory.getLogger(ProductSoldOutListener.class);

    private final StaffService staffService;
    private final EmailClient emailClient;

    public ProductSoldOutListener(StaffService staffService, EmailClient emailClient) {
        this.staffService = staffService;
        this.emailClient = emailClient;
    }

    // Send only after the availability change has committed.
    @Async
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    void notifyProcurement(ProductSoldOut event) {
        var message = """
                Das Produkt „%s“ wurde als ausverkauft markiert.

                Bitte prüfe, ob es nachbestellt werden muss.
                """.formatted(event.productName());

        for (String email : staffService.getActiveProcurementEmails()) {
            try {
                emailClient.send(email, "Produkt ausverkauft", message);
            } catch (RuntimeException exception) {
                log.warn("Stockout notification failed for product {}: {}",
                        event.productId(), exception.getClass().getSimpleName());
            }
        }
    }
}
