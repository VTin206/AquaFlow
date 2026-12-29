package com.aquaflow.customer.api.dto;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.OffsetDateTime;

/**
 * Hồ sơ khách kèm số liệu cho danh sách và hồ sơ khách: các trường của {@link CustomerResponse}
 * cộng số đơn (không tính đơn hủy), lần mua gần nhất, địa chỉ giao của đơn gần nhất,
 * số còn phải thu, số vỏ và tiền cọc khách đang giữ. {@code accountEmail}/{@code accountStatus} (ACTIVE, INACTIVE)
 * là tài khoản khách tự đăng ký trên web; {@code accountStatus} null khi khách chưa có tài khoản.
 */
public record CustomerSummary(
        Long id,
        String fullName,
        String phone,
        Instant createdAt,
        String customerType,
        String area,
        String note,
        long orderCount,
        OffsetDateTime lastOrderAt,
        String lastDeliveryAddress,
        BigDecimal due,
        long bottlesHeld,
        BigDecimal depositHeld,
        String accountEmail,
        String accountStatus
) {
    public CustomerSummary(Long id, String fullName, String phone, Instant createdAt, String customerType, String area,
            String note, long orderCount, OffsetDateTime lastOrderAt, String lastDeliveryAddress, BigDecimal due,
            long bottlesHeld, BigDecimal depositHeld) {
        this(id, fullName, phone, createdAt, customerType, area, note, orderCount, lastOrderAt, lastDeliveryAddress, due,
                bottlesHeld, depositHeld, null, null);
    }
}
