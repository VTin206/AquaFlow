package com.aquaflow.messageorder.domain;

import jakarta.persistence.*;

import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;

@Entity
@Table(name = "order_drafts")
public class OrderDraft {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private MessageChannel channel;

    @Column(name = "customer_id")
    private Long customerId;

    @Column(name = "external_user_id", length = 200)
    private String externalUserId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private Status status = Status.NEEDS_INFO;

    @Column(name = "recipient_name", length = 150)
    private String recipientName;

    @Column(name = "recipient_phone", length = 20)
    private String recipientPhone;

    @Column(name = "delivery_address", columnDefinition = "TEXT")
    private String deliveryAddress;

    @Column(name = "delivery_area", length = 150)
    private String deliveryArea;

    @Column(name = "requested_delivery_at")
    private OffsetDateTime requestedDeliveryAt;

    @Column(name = "requested_delivery_until")
    private OffsetDateTime requestedDeliveryUntil;

    @Column(name = "pending_start_time")
    private LocalTime pendingStartTime;

    @Column(name = "pending_end_time")
    private LocalTime pendingEndTime;

    @Column(length = 500)
    private String note;

    @Column(name = "product_questions", columnDefinition = "TEXT")
    private String productQuestions;

    @Column(name = "phone_verified", nullable = false)
    private boolean phoneVerified;

    /** Số tầng đi thang bộ để tính phí giao như đơn web; 0 khi không đi thang bộ hoặc khách chưa nhập. */
    @Column(name = "stair_floor", nullable = false)
    private int stairFloor;

    @Column(name = "confirmed_order_id", unique = true)
    private Long confirmedOrderId;

    @Column(name = "expires_at", nullable = false)
    private OffsetDateTime expiresAt;

    @Column(name = "created_at", nullable = false, updatable = false)
    private OffsetDateTime createdAt = OffsetDateTime.now();

    @Column(name = "updated_at", nullable = false)
    private OffsetDateTime updatedAt = timestamp();

    @OneToMany(mappedBy = "draft", cascade = CascadeType.ALL, orphanRemoval = true)
    private List<OrderDraftItem> items = new ArrayList<>();

    protected OrderDraft() {}

    public OrderDraft(
            MessageChannel channel,
            Long customerId,
            String externalUserId,
            OffsetDateTime expiresAt) {
        this.channel = channel;
        this.customerId = customerId;
        this.externalUserId = externalUserId;
        this.expiresAt = expiresAt;
    }

    public void updateDetails(
            String name,
            String phone,
            String address,
            String area,
            OffsetDateTime at,
            OffsetDateTime until,
            String note,
            boolean verified) {
        recipientName = name;
        recipientPhone = phone;
        deliveryAddress = address;
        deliveryArea = area;
        requestedDeliveryAt = at;
        requestedDeliveryUntil = until;
        this.note = note;
        phoneVerified = verified;
        touch();
    }

    public void replaceItems(List<OrderDraftItem> next) {
        items.removeIf(
                current ->
                        next.stream()
                                .noneMatch(
                                        item ->
                                                item.getProductId()
                                                        .equals(current.getProductId())));
        for (OrderDraftItem item : next) {
            items.stream()
                    .filter(current -> current.getProductId().equals(item.getProductId()))
                    .findFirst()
                    .ifPresentOrElse(
                            current -> current.changeQuantity(item.getQuantity()),
                            () -> addItem(item));
        }
        touch();
    }

    public String getProductQuestions() {
        return productQuestions;
    }

    public void setProductQuestions(String value) {
        productQuestions = value;
    }

    public void addItem(OrderDraftItem item) {
        item.attach(this);
        items.add(item);
        touch();
    }

    public void setStatus(Status value) {
        status = value;
        touch();
    }

    public void confirm(Long orderId) {
        if (status != Status.READY) throw new IllegalStateException("Draft is not ready");
        confirmedOrderId = orderId;
        status = Status.CONFIRMED;
        touch();
    }

    public void verifyPhone(String phone, Long linkedCustomerId) {
        recipientPhone = phone;
        customerId = linkedCustomerId;
        phoneVerified = true;
        touch();
    }

    public OffsetDateTime getUpdatedAt() {
        return updatedAt;
    }

    private void touch() {
        updatedAt = timestamp();
    }

    private static OffsetDateTime timestamp() {
        return OffsetDateTime.now(ZoneOffset.UTC).truncatedTo(java.time.temporal.ChronoUnit.MICROS);
    }

    public Long getId() {
        return id;
    }

    public MessageChannel getChannel() {
        return channel;
    }

    public Long getCustomerId() {
        return customerId;
    }

    public String getExternalUserId() {
        return externalUserId;
    }

    public Status getStatus() {
        return status;
    }

    public String getRecipientName() {
        return recipientName;
    }

    public String getRecipientPhone() {
        return recipientPhone;
    }

    public String getDeliveryAddress() {
        return deliveryAddress;
    }

    public String getDeliveryArea() {
        return deliveryArea;
    }

    public OffsetDateTime getRequestedDeliveryAt() {
        return requestedDeliveryAt;
    }

    public OffsetDateTime getRequestedDeliveryUntil() {
        return requestedDeliveryUntil;
    }

    public LocalTime getPendingStartTime() {
        return pendingStartTime;
    }

    public LocalTime getPendingEndTime() {
        return pendingEndTime;
    }

    public void setPendingDeliveryTimes(LocalTime start, LocalTime end) {
        pendingStartTime = start;
        pendingEndTime = end;
        touch();
    }

    public String getNote() {
        return note;
    }

    public boolean isPhoneVerified() {
        return phoneVerified;
    }

    public int getStairFloor() {
        return stairFloor;
    }

    public void setStairFloor(int floor) {
        if (floor < 0 || floor > 30) throw new IllegalArgumentException("Số tầng phải từ 0 đến 30");
        if (floor == stairFloor) return;
        stairFloor = floor;
        touch();
    }

    public Long getConfirmedOrderId() {
        return confirmedOrderId;
    }

    public OffsetDateTime getExpiresAt() {
        return expiresAt;
    }

    public OffsetDateTime getCreatedAt() {
        return createdAt;
    }

    public List<OrderDraftItem> getItems() {
        return items;
    }

    public enum Status {
        NEEDS_INFO,
        READY,
        CONFIRMED,
        CANCELLED,
        EXPIRED
    }
}
