package com.aquaflow.customer.order.api.dto;

import com.aquaflow.customer.order.domain.FulfillmentType;
import com.aquaflow.customer.order.domain.OrderStatus;
import com.aquaflow.customer.order.domain.PaymentStatus;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;

/**
 * Thông tin khách xem được khi tra cứu đơn: không có id nội bộ, người tạo, ghi chú hay lịch sử thao tác.
 * Số điện thoại chỉ hiện dạng che (090****567).
 */
public record PublicOrderResponse(
        String orderCode,
        OrderStatus status,
        FulfillmentType fulfillmentType,
        PaymentStatus paymentStatus,
        boolean deliveryFailed,
        String recipientName,
        String recipientPhone,
        String deliveryAddress,
        String deliveryArea,
        OffsetDateTime requestedDeliveryAt,
        BigDecimal subtotal,
        BigDecimal discountAmount,
        BigDecimal deliveryFee,
        BigDecimal total,
        BigDecimal paid,
        BigDecimal due,
        OffsetDateTime createdAt,
        OffsetDateTime confirmedAt,
        OffsetDateTime deliveredAt,
        OffsetDateTime cancelledAt,
        String trackingToken,
        List<Item> items,
        /** Cuối khung giờ giao; null khi hẹn một mốc giờ requestedDeliveryAt. */
        OffsetDateTime requestedDeliveryUntil,
        /** Cách khách chọn trả tiền khi đặt đơn web; null với đơn tại quầy và đơn cũ. */
        com.aquaflow.customer.order.domain.PaymentMethod paymentMethod,
        /** Khách báo chưa có vỏ nên cọc vỏ mới; tiền cọc thu riêng khi giao, không nằm trong total. */
        boolean depositRequested
) {

    public PublicOrderResponse(String orderCode, OrderStatus status, FulfillmentType fulfillmentType,
            PaymentStatus paymentStatus, boolean deliveryFailed, String recipientName, String recipientPhone,
            String deliveryAddress, String deliveryArea, OffsetDateTime requestedDeliveryAt, BigDecimal subtotal,
            BigDecimal discountAmount, BigDecimal deliveryFee, BigDecimal total, BigDecimal paid, BigDecimal due,
            OffsetDateTime createdAt, OffsetDateTime confirmedAt, OffsetDateTime deliveredAt,
            OffsetDateTime cancelledAt, String trackingToken, List<Item> items, OffsetDateTime requestedDeliveryUntil) {
        this(orderCode, status, fulfillmentType, paymentStatus, deliveryFailed, recipientName, recipientPhone,
                deliveryAddress, deliveryArea, requestedDeliveryAt, subtotal, discountAmount, deliveryFee, total,
                paid, due, createdAt, confirmedAt, deliveredAt, cancelledAt, trackingToken, items,
                requestedDeliveryUntil, null, false);
    }

    public PublicOrderResponse(String orderCode, OrderStatus status, FulfillmentType fulfillmentType,
            PaymentStatus paymentStatus, boolean deliveryFailed, String recipientName, String recipientPhone,
            String deliveryAddress, String deliveryArea, OffsetDateTime requestedDeliveryAt, BigDecimal subtotal,
            BigDecimal discountAmount, BigDecimal deliveryFee, BigDecimal total, BigDecimal paid, BigDecimal due,
            OffsetDateTime createdAt, OffsetDateTime confirmedAt, OffsetDateTime deliveredAt,
            OffsetDateTime cancelledAt, String trackingToken, List<Item> items) {
        this(orderCode, status, fulfillmentType, paymentStatus, deliveryFailed, recipientName, recipientPhone,
                deliveryAddress, deliveryArea, requestedDeliveryAt, subtotal, discountAmount, deliveryFee, total,
                paid, due, createdAt, confirmedAt, deliveredAt, cancelledAt, trackingToken, items, null);
    }

    public record Item(
            Long productId,
            String productName,
            String unit,
            Integer quantity,
            BigDecimal unitPrice,
            BigDecimal lineTotal
    ) {
    }
}
