package com.aquaflow.payment.sepay;

import java.math.BigDecimal;
import java.time.OffsetDateTime;

public final class SepayDtos {
    private SepayDtos() {
    }

    /** Thân webhook SePay gửi khi tài khoản có giao dịch (https://docs.sepay.vn/tich-hop-webhooks.html). */
    public record Webhook(Long id, String gateway, String transactionDate, String accountNumber, String code,
            String content, String transferType, BigDecimal transferAmount, String referenceCode, String description) {
    }

    /**
     * Thông tin để khách chuyển khoản cho một đơn. status: PENDING (đang chờ tiền), PAID (đã thu đủ),
     * UNAVAILABLE (đơn chưa xác nhận/đã hủy hoặc cửa hàng chưa có tài khoản nhận tiền). Khi không phải PENDING
     * thì paymentCode và amount là null.
     */
    public record PaymentRequest(long orderId, String status, String paymentCode, BigDecimal amount,
            String bankName, String bankAccount, String bankHolder) {
    }

    /** Giao dịch SePay đã nhận, dùng cho màn đối soát thủ công. */
    public record Transaction(long id, long sepayId, String gateway, String transactionDate, String accountNumber,
            BigDecimal amount, String content, String referenceCode, String paymentCode, Long orderId, String orderCode,
            Long paymentId, String result, OffsetDateTime receivedAt) {
    }
}
