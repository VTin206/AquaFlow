package com.aquaflow.messageorder.application;

import static org.assertj.core.api.Assertions.*;

import org.junit.jupiter.api.Test;

import java.time.LocalTime;

class MockOrderParserProviderTest {
    private final MockOrderParserProvider parser = new MockOrderParserProvider();

    @Test
    void extractsProductQuantityPhoneAddressAndDate() {
        var result =
                parser.parse(
                        "Mình muốn 2 thùng Aquafina, địa chỉ: 12 Lê Lợi, phường: Phường An Khánh,"
                            + " người nhận: Lan, 0901234567, 2026-12-05");
        assertThat(result.items()).hasSize(1);
        assertThat(result.items().getFirst().quantity()).isEqualTo(2);
        assertThat(result.items().getFirst().productText()).contains("Aquafina");
        assertThat(result.recipientPhone()).isEqualTo("0901234567");
        assertThat(result.deliveryAddress()).isEqualTo("12 Lê Lợi");
        assertThat(result.requestedAt().toLocalTime()).isEqualTo(LocalTime.MIDNIGHT);
    }

    @Test
    void separatesMultipleRequestedProducts() {
        var result = parser.parse("đặt 2 Aquafina và 3 Dasani");
        assertThat(result.items())
                .extracting(OrderMessageParser.RequestedItem::quantity)
                .containsExactly(2, 3);
    }

    @Test
    void rejectsEmptyAndOversizedInput() {
        assertThatThrownBy(() -> parser.parse(" ")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> parser.parse("x".repeat(2001)))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
