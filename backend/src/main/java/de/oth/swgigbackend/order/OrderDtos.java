package de.oth.swgigbackend.order;

import com.fasterxml.jackson.annotation.JsonUnwrapped;
import de.oth.swgigbackend.preparation.application.PreparationTicketService.OrderStatus;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

public final class OrderDtos {
    private OrderDtos() {
    }

    // The client creates one key per order attempt and sends it again when retrying.
    // cartVersion is the version of the cart the guest saw when placing the order.
    public record SubmitInput(@NotNull UUID submissionKey, @NotBlank @Size(max = 64) String cartVersion) {}

    // receiptEmail is only sent when the guest asked for a confirmation by email.
    public record ServiceSubmitInput(@NotNull UUID submissionKey, @NotBlank @Size(max = 64) String cartVersion,
                                     @Email @Size(min = 3, max = 254) String receiptEmail) {}

    public record ExtraView(UUID extraId, String name, int quantity, BigDecimal surcharge) {}

    public record ItemView(UUID id, UUID productId, String name, int quantity, String note,
                           List<ExtraView> extras, BigDecimal unitPrice, BigDecimal total) {}

    public record OrderView(UUID id, String tableName, OrderSource source, Instant submittedAt,
                            List<ItemView> items, BigDecimal total, String currency) {}

    // An order as its guests see it. Names of staff and the reasons for corrections are left out.
    public record GuestOrderView(@JsonUnwrapped OrderView order, OrderStatus status,
                                 List<GuestAmendmentView> amendments,
                                 List<GuestClarificationView> clarifications) {}

    public record GuestAmendmentView(UUID id, OrderAmendment.Status status, Instant updatedAt,
                                     List<AmendmentChange> changes) {
        static GuestAmendmentView from(OrderAmendment amendment) {
            return new GuestAmendmentView(amendment.id, amendment.status, amendment.updatedAt,
                    List.copyOf(amendment.changes));
        }
    }

    public record GuestClarificationView(UUID id, long version, String productName, String note, String question,
                                         OrderClarification.Status status, String reply) {
        static GuestClarificationView from(OrderClarification clarification) {
            return new GuestClarificationView(clarification.id, clarification.version, clarification.productName,
                    clarification.note, clarification.question, clarification.status, clarification.reply);
        }
    }

    public record ReceiptView(String email, OrderReceipt.Status status) {}

    // For staff only: guests of the table must not see the address or why an order was corrected.
    // receipt is null if none was requested.
    public record ServiceOrderView(OrderView order, ReceiptView receipt,
                                   List<AmendmentDtos.AmendmentView> amendments,
                                   List<ClarificationDtos.ClarificationView> clarifications) {}
}
