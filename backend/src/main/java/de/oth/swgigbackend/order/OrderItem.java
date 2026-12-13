package de.oth.swgigbackend.order;

import de.oth.swgigbackend.cart.CartDtos;
import jakarta.persistence.CollectionTable;
import jakarta.persistence.Column;
import jakarta.persistence.ElementCollection;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.OrderColumn;
import jakarta.persistence.Table;
import org.hibernate.annotations.Immutable;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

@Entity
@Immutable
@Table(name = "customer_order_items")
class OrderItem {
    @Id
    UUID id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "order_id", nullable = false)
    CustomerOrder order;

    @Column(name = "line_number", nullable = false)
    int lineNumber;

    @Column(nullable = false)
    UUID productId;

    @Column(nullable = false)
    String productName;

    @Column(nullable = false)
    int quantity;

    @Column(nullable = false, length = 500)
    String note;

    // Product price plus extras for one serving
    @Column(nullable = false, precision = 12, scale = 2)
    BigDecimal unitPrice;

    @Column(nullable = false, precision = 12, scale = 2)
    BigDecimal total;

    // The kitchen or bar station that received this item, needed for later corrections (US21/US22).
    @Column(nullable = false)
    UUID stationId;

    @ElementCollection
    @CollectionTable(name = "customer_order_item_extras", joinColumns = @JoinColumn(name = "item_id"))
    @OrderColumn(name = "extra_position")
    List<OrderedExtra> extras = new ArrayList<>();

    protected OrderItem() {
    }

    OrderItem(CustomerOrder order, int lineNumber, CartDtos.ItemView item) {
        this.id = UUID.randomUUID();
        this.order = order;
        this.lineNumber = lineNumber;
        this.productId = item.productId();
        this.productName = item.name();
        this.quantity = item.quantity();
        this.note = item.note();
        this.unitPrice = item.unitPrice();
        this.total = item.total();
        for (var extra : item.extras()) {
            extras.add(new OrderedExtra(extra.extraId(), extra.name(), extra.quantity(), extra.surcharge()));
        }
    }
}
