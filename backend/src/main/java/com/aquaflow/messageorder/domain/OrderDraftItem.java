package com.aquaflow.messageorder.domain;

import jakarta.persistence.*;

@Entity
@Table(
        name = "order_draft_items",
        uniqueConstraints =
                @UniqueConstraint(
                        name = "uq_order_draft_items_product",
                        columnNames = {"draft_id", "product_id"}))
public class OrderDraftItem {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "draft_id", nullable = false)
    private OrderDraft draft;

    @Column(name = "product_id", nullable = false)
    private Long productId;

    @Column(nullable = false)
    private int quantity;

    protected OrderDraftItem() {}

    public OrderDraftItem(Long productId, int quantity) {
        this.productId = productId;
        this.quantity = quantity;
    }

    void attach(OrderDraft draft) {
        this.draft = draft;
    }

    public Long getProductId() {
        return productId;
    }

    public int getQuantity() {
        return quantity;
    }

    void changeQuantity(int quantity) {
        this.quantity = quantity;
    }
}
