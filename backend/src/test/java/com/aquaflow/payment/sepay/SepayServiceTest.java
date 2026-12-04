package com.aquaflow.payment.sepay;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class SepayServiceTest {
    @Test
    void findsPaymentCodeInCodeFieldOrTransferContent() {
        assertThat(SepayService.paymentCode("AQF7K2M9QXP", null)).isEqualTo("AQF7K2M9QXP");
        assertThat(SepayService.paymentCode(null, "MBVCB.123 aqf7k2m9qxp chuyen tien nuoc")).isEqualTo("AQF7K2M9QXP");
        assertThat(SepayService.paymentCode(null, "NGUYEN VAN A CHUYEN TIEN AQF7K2M9QXP FT2412")).isEqualTo("AQF7K2M9QXP");
    }

    @Test
    void ignoresContentWithoutAValidCode() {
        assertThat(SepayService.paymentCode(null, "chuyen tien mua nuoc")).isNull();
        assertThat(SepayService.paymentCode(null, "AQF7K2M")).isNull();
        // 0, O, 1, I, L không có trong bảng ký tự của mã.
        assertThat(SepayService.paymentCode(null, "AQF0O1IL2345")).isNull();
        assertThat(SepayService.paymentCode(null, null)).isNull();
    }
}
