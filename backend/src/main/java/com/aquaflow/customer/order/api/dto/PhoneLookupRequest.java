package com.aquaflow.customer.order.api.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/** Khách tra cứu các đơn đã đặt chỉ bằng số điện thoại đặt hàng. */
public record PhoneLookupRequest(
        @NotBlank(message = "Nhập số điện thoại đặt hàng")
        @Size(max = 20, message = "Số điện thoại không hợp lệ")
        String phone
) {
}
