package com.aquaflow.customer.order.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.PrePersist;
import jakarta.persistence.Table;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.Objects;

@Entity
@Table(name = "orders")
public class Order {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "order_code", nullable = false, unique = true, length = 50)
    private String orderCode;

    @Column(name = "customer_id")
    private Long customerId;

    @Column(name = "created_by")
    private Long createdBy;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private OrderChannel channel;

    @Enumerated(EnumType.STRING)
    @Column(name = "fulfillment_type", nullable = false, length = 20)
    private FulfillmentType fulfillmentType;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 32)
    private OrderStatus status = OrderStatus.PENDING;

    @Enumerated(EnumType.STRING)
    @Column(name = "payment_status", nullable = false, length = 20)
    private PaymentStatus paymentStatus = PaymentStatus.UNPAID;

    /** Cách khách chọn trả tiền khi đặt đơn web; null với đơn tại quầy và đơn cũ. */
    @Enumerated(EnumType.STRING)
    @Column(name = "payment_method", length = 16)
    private PaymentMethod paymentMethod;

    @Column(name = "delivery_failed", nullable = false)
    private boolean deliveryFailed;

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

    /** Cuối khung giờ giao khách chọn; null khi hẹn một mốc giờ. */
    @Column(name = "requested_delivery_until")
    private OffsetDateTime requestedDeliveryUntil;

    @Column(name = "subtotal", nullable = false, precision = 14, scale = 2)
    private BigDecimal subtotal = BigDecimal.ZERO;

    @Column(name = "discount_amount", nullable = false, precision = 14, scale = 2)
    private BigDecimal discountAmount = BigDecimal.ZERO;

    @Column(name = "delivery_fee", nullable = false, precision = 14, scale = 2)
    private BigDecimal deliveryFee = BigDecimal.ZERO;

    @Column(name = "created_at", nullable = false, updatable = false)
    private OffsetDateTime createdAt;

    @Column(name = "confirmed_at")
    private OffsetDateTime confirmedAt;

    @Column(name = "cancelled_at")
    private OffsetDateTime cancelledAt;

    @Column(columnDefinition = "TEXT")
    private String note;

    /** Khóa bí mật của liên kết tra cứu đơn cho khách; cấp khi tạo đơn, đơn cũ được cấp khi tra cứu lần đầu. */
    @Column(name = "tracking_token", length = 64, unique = true, updatable = false)
    private String trackingToken;

    /** Số tầng đi thang bộ khách khai khi đặt đơn web giao tận nơi; null với đơn khác hoặc đơn cũ không rõ số tầng. */
    @Column(name = "stair_floor")
    private Integer stairFloor;

    protected Order() {
    }

    public Order(
            String orderCode,
            Long customerId,
            Long createdBy,
            OrderChannel channel,
            FulfillmentType fulfillmentType,
            String recipientName,
            String recipientPhone,
            String deliveryAddress,
            String deliveryArea,
            OffsetDateTime requestedDeliveryAt,
            BigDecimal deliveryFee,
            String note) {

        this.orderCode = Objects.requireNonNull(orderCode, "Order code is required");
        this.channel = Objects.requireNonNull(channel, "Order channel is required");
        this.fulfillmentType = Objects.requireNonNull(
                fulfillmentType,
                "Fulfillment type is required");

        this.customerId = customerId;
        this.createdBy = createdBy;
        this.recipientName = recipientName;
        this.recipientPhone = recipientPhone;
        this.deliveryAddress = deliveryAddress;
        this.deliveryArea = deliveryArea;
        this.requestedDeliveryAt = requestedDeliveryAt;
        this.deliveryFee = requireNonNegative(deliveryFee, "Delivery fee");
        this.note = note;
        this.status = OrderStatus.PENDING;
        this.paymentStatus = PaymentStatus.UNPAID;
        this.subtotal = BigDecimal.ZERO;
        this.discountAmount = BigDecimal.ZERO;
        this.createdAt = OffsetDateTime.now();
    }

    public void updateAmounts(
            BigDecimal subtotal,
            BigDecimal discountAmount,
            BigDecimal deliveryFee) {

        BigDecimal validatedSubtotal =
                requireNonNegative(subtotal, "Subtotal");
        BigDecimal validatedDiscount =
                requireNonNegative(discountAmount, "Discount amount");
        BigDecimal validatedDeliveryFee =
                requireNonNegative(deliveryFee, "Delivery fee");

        if (validatedDiscount.compareTo(validatedSubtotal) > 0) {
            throw new IllegalArgumentException(
                    "Discount amount cannot exceed subtotal");
        }

        this.subtotal = validatedSubtotal;
        this.discountAmount = validatedDiscount;
        this.deliveryFee = validatedDeliveryFee;
    }

    /**
     * Sửa thông tin nhận hàng khi cửa hàng chưa chuẩn bị hàng (chờ xác nhận hoặc đã xác nhận); kênh và hình thức nhận
     * giữ nguyên. Phí giao do {@link #updateAmounts} đặt lại.
     */
    public void updateDetails(String recipientName, String recipientPhone, String deliveryAddress, String deliveryArea,
                              OffsetDateTime requestedDeliveryAt, OffsetDateTime requestedDeliveryUntil, String note) {
        if (status != OrderStatus.PENDING && status != OrderStatus.CONFIRMED) {
            throw new com.aquaflow.shared.api.ConflictException("Chỉ sửa được đơn chờ xác nhận hoặc đã xác nhận, chưa lên chuyến");
        }
        this.recipientName = recipientName;
        this.recipientPhone = recipientPhone;
        this.deliveryAddress = deliveryAddress;
        this.deliveryArea = deliveryArea;
        this.requestedDeliveryAt = requestedDeliveryAt;
        scheduleDeliveryUntil(requestedDeliveryUntil);
        this.note = note;
    }

    /** Lưu số tầng đi thang bộ để tính lại phí giao khi sửa đơn. */
    public void recordStairFloor(int floor) {
        if (floor < 0 || floor > 30) throw new IllegalArgumentException("Stair floor must be between 0 and 30");
        this.stairFloor = floor;
    }

    public Integer getStairFloor() {
        return stairFloor;
    }

    /** Đặt cuối khung giờ giao (null: hẹn một mốc giờ); khung phải hợp lệ với giờ bắt đầu đang có. */
    public void scheduleDeliveryUntil(OffsetDateTime requestedDeliveryUntil) {
        if (!DeliveryWindow.isValid(requestedDeliveryAt, requestedDeliveryUntil)) {
            throw new com.aquaflow.shared.api.BadRequestException("Khung giờ giao không hợp lệ");
        }
        this.requestedDeliveryUntil = requestedDeliveryUntil;
    }

    public BigDecimal getTotal() {
        return subtotal.subtract(discountAmount).add(deliveryFee);
    }

    @PrePersist
    protected void onCreate() {
        if (createdAt == null) {
            createdAt = OffsetDateTime.now();
        }
        if (status == null) {
            status = OrderStatus.PENDING;
        }
        if (paymentStatus == null) {
            paymentStatus = PaymentStatus.UNPAID;
        }
        if (subtotal == null) {
            subtotal = BigDecimal.ZERO;
        }
        if (discountAmount == null) {
            discountAmount = BigDecimal.ZERO;
        }
        if (deliveryFee == null) {
            deliveryFee = BigDecimal.ZERO;
        }
    }

    private BigDecimal requireNonNegative(BigDecimal value, String fieldName) {
        Objects.requireNonNull(value, fieldName + " is required");

        if (value.signum() < 0) {
            throw new IllegalArgumentException(
                    fieldName + " cannot be negative");
        }

        return value;
    }

    public void transitionTo(OrderStatus nextStatus) {
        if (!OrderStatusPolicy.canTransition(
                this.status,
                nextStatus,
                this.fulfillmentType)) {
            throw new InvalidOrderStatusTransitionException(
                    "Invalid order status transition from "
                            + this.status
                            + " to "
                            + nextStatus);
        }

        this.status = nextStatus;

        OffsetDateTime now = OffsetDateTime.now();

        if (nextStatus == OrderStatus.CONFIRMED
                && this.confirmedAt == null) {
            this.confirmedAt = now;
        }

        if (nextStatus == OrderStatus.CANCELLED) {
            this.cancelledAt = now;
        }
    }

    /** Đơn tại quầy bàn giao được ngay khi đã xác nhận; đơn giao phải lên chuyến (PREPARING) trước. */
    public boolean canDispatch() {
        return status == OrderStatus.PREPARING
                || (status == OrderStatus.CONFIRMED && fulfillmentType == FulfillmentType.COUNTER);
    }

    /** Đơn rời chuyến chưa xuất kho: về "Đã xác nhận" (vẫn giữ hàng) để sửa, hủy hoặc xếp chuyến khác. */
    public void returnToConfirmed() {
        if (status != OrderStatus.PREPARING || deliveryFailed) {
            throw new com.aquaflow.shared.api.ConflictException("Đơn không ở trạng thái chờ xuất kho");
        }
        status = OrderStatus.CONFIRMED;
    }

    public void markDispatched() {
        if (!canDispatch()) {
            throw new com.aquaflow.shared.api.ConflictException("Chỉ xuất kho đơn giao đã xếp chuyến hoặc đơn tại quầy đã xác nhận");
        }
        status = fulfillmentType == FulfillmentType.DELIVERY
                ? OrderStatus.OUT_FOR_DELIVERY
                : OrderStatus.DELIVERED;
    }

    /** Hủy lần xuất kho khi chuyến chưa rời cửa hàng: đơn về lại bước đã lên chuyến, chờ xuất kho. */
    public void undoDispatch() {
        if (status != OrderStatus.OUT_FOR_DELIVERY || fulfillmentType != FulfillmentType.DELIVERY) {
            throw new com.aquaflow.shared.api.ConflictException("Đơn không ở trạng thái đã xuất kho chờ đi giao");
        }
        status = OrderStatus.PREPARING;
    }

    public void prepareForRedelivery() {
        if (!OrderStatusPolicy.canPrepareForRedelivery(status, fulfillmentType, deliveryFailed)) {
            throw new com.aquaflow.shared.api.ConflictException(
                    "Chỉ đơn DELIVERY đã giao thất bại mới được đưa vào quy trình giao lại");
        }
        status = OrderStatus.PREPARING;
        cancelledAt = null;
    }

    /** Khách không nhận lại đơn giao thất bại: đơn đã hủy hẳn, không còn chờ xếp chuyến giao lại. */
    public void declineRedelivery() {
        if (!OrderStatusPolicy.canPrepareForRedelivery(status, fulfillmentType, deliveryFailed)) {
            throw new com.aquaflow.shared.api.ConflictException("Đơn không ở danh sách chờ giao lại");
        }
        deliveryFailed = false;
    }

    public void cancelPreparedRedelivery() {
        if (status != OrderStatus.PREPARING || fulfillmentType != FulfillmentType.DELIVERY || !deliveryFailed) {
            throw new com.aquaflow.shared.api.ConflictException("Đơn không ở trạng thái chuẩn bị giao lại");
        }
        status = OrderStatus.CANCELLED;
        cancelledAt = OffsetDateTime.now();
    }

    public Long getId() {
        return id;
    }

    public String getOrderCode() {
        return orderCode;
    }

    public Long getCustomerId() {
        return customerId;
    }

    public Long getCreatedBy() {
        return createdBy;
    }

    public OrderChannel getChannel() {
        return channel;
    }

    public FulfillmentType getFulfillmentType() {
        return fulfillmentType;
    }

    public boolean isDeliveryFailed() {
        return deliveryFailed;
    }

    public OrderStatus getStatus() {
        return status;
    }

    public PaymentStatus getPaymentStatus() {
        return paymentStatus;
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

    public PaymentMethod getPaymentMethod() {
        return paymentMethod;
    }

    /** Ghi cách khách chọn trả tiền lúc đặt đơn web; chỉ đặt một lần khi tạo đơn. */
    public void choosePaymentMethod(PaymentMethod paymentMethod) {
        this.paymentMethod = paymentMethod;
    }

    public BigDecimal getSubtotal() {
        return subtotal;
    }

    public BigDecimal getDiscountAmount() {
        return discountAmount;
    }

    public BigDecimal getDeliveryFee() {
        return deliveryFee;
    }

    public OffsetDateTime getCreatedAt() {
        return createdAt;
    }

    public OffsetDateTime getConfirmedAt() {
        return confirmedAt;
    }

    public OffsetDateTime getCancelledAt() {
        return cancelledAt;
    }

    public String getNote() {
        return note;
    }

    public String getTrackingToken() {
        return trackingToken;
    }

    /** Chỉ cấp một lần cho đơn mới; đơn đã lưu được cấp qua OrderTrackingRepository. */
    public void assignTrackingToken(String token) {
        if (trackingToken == null) {
            trackingToken = Objects.requireNonNull(token, "Tracking token is required");
        }
    }
}
