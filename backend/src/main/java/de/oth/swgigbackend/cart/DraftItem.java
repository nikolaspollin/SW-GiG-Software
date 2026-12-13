package de.oth.swgigbackend.cart;

import jakarta.persistence.CollectionTable;
import jakarta.persistence.Column;
import jakarta.persistence.ElementCollection;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.MapKeyColumn;
import jakarta.persistence.Table;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

@Entity
@Table(name = "order_draft_items")
class DraftItem {
    @Id
    UUID id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "draft_id", nullable = false)
    OrderDraft draft;

    @Column(nullable = false, updatable = false)
    UUID productId;

    @Column(nullable = false)
    int quantity;

    @Column(nullable = false, length = 500)
    String note;

    // extra id -> quantity per serving
    @ElementCollection
    @CollectionTable(name = "order_draft_item_extras", joinColumns = @JoinColumn(name = "item_id"))
    @MapKeyColumn(name = "extra_id")
    @Column(name = "quantity", nullable = false)
    Map<UUID, Integer> extras = new HashMap<>();

    protected DraftItem() {
    }

    DraftItem(OrderDraft draft, UUID productId) {
        this.id = UUID.randomUUID();
        this.draft = draft;
        this.productId = productId;
    }

    void update(CartDtos.ItemInput input) {
        quantity = input.quantity();
        note = input.note() == null ? "" : input.note().strip();
        extras.clear();
        input.extras().forEach(extra -> extras.put(extra.extraId(), extra.quantity()));
    }
}
