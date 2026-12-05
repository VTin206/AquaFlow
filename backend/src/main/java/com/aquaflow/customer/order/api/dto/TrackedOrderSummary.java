package com.aquaflow.customer.order.api.dto;

import com.aquaflow.customer.order.domain.FulfillmentType;
import com.aquaflow.customer.order.domain.OrderStatus;
import com.aquaflow.customer.order.domain.PaymentStatus;

import java.math.BigDecimal;
import java.time.OffsetDateTime;

/**
 * Một dòng trong danh sách đơn khi tra bằng số điện thoại: không có tên, địa chỉ hay sản phẩm.
 * Khách mở chi tiết bằng liên kết riêng trackingToken.
 */
public record TrackedOrderSummary(
        String orderCode,
        OrderStatus status,
        FulfillmentType fulfillmentType,
        PaymentStatus paymentStatus,
        boolean deliveryFailed,
        BigDecimal total,
        BigDecimal paid,
        BigDecimal due,
        OffsetDateTime createdAt,
        OffsetDateTime deliveredAt,
        OffsetDateTime cancelledAt,
        String trackingToken
) {
}
