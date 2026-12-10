package com.aquaflow.customer.order.api.dto;

import com.aquaflow.customer.order.domain.FulfillmentType;
import com.aquaflow.customer.order.domain.OrderStatus;
import com.aquaflow.customer.order.domain.PaymentStatus;

import java.math.BigDecimal;
import java.time.OffsetDateTime;

/**
 * Một dòng trong danh sách đơn khi tra bằng số điện thoại: không có tên, địa chỉ, sản phẩm hay liên kết riêng,
 * và mã đơn đã che ({@code AF-••••QX}). Ai biết số điện thoại cũng chỉ thấy trạng thái; muốn xem chi tiết phải nhập
 * đúng mã đơn (POST /order-tracking/lookups).
 */
public record TrackedOrderSummary(
        String maskedOrderCode,
        OrderStatus status,
        FulfillmentType fulfillmentType,
        PaymentStatus paymentStatus,
        boolean deliveryFailed,
        BigDecimal total,
        BigDecimal paid,
        BigDecimal due,
        OffsetDateTime createdAt,
        OffsetDateTime deliveredAt,
        OffsetDateTime cancelledAt
) {
}
