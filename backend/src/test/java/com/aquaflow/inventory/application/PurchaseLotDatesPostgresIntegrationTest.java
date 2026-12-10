package com.aquaflow.inventory.application;

import com.aquaflow.inventory.api.dto.PurchaseItemRequest;
import com.aquaflow.inventory.api.dto.PurchaseReceiptRequest;
import com.aquaflow.shared.api.BadRequestException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Sửa ngày của lô gõ nhầm trong phiếu nhập nháp; lô đã có hàng thì giữ nguyên ngày. */
@SpringBootTest(properties = "app.jwt.secret=test-test-test-test-test-test-test-test")
@EnabledIfEnvironmentVariable(named = "DB_URL", matches = ".+")
class PurchaseLotDatesPostgresIntegrationTest {
    @Autowired JdbcTemplate jdbc;
    @Autowired PurchaseReceiptService receipts;

    private long supplier;
    private long product;
    private String lot;
    private long user;

    @BeforeEach
    void setUp() {
        String tag = UUID.randomUUID().toString().substring(0, 8);
        jdbc.update("INSERT INTO roles(code, name) VALUES ('SALES_STAFF','Sales') ON CONFLICT (code) DO NOTHING");
        user = jdbc.queryForObject("""
                INSERT INTO users(role_id, full_name, email, password_hash)
                VALUES ((SELECT id FROM roles WHERE code = 'SALES_STAFF'), 'Kho', ?, 'unused') RETURNING id
                """, Long.class, tag + "@lot.test");
        supplier = jdbc.queryForObject("INSERT INTO suppliers(name) VALUES (?) RETURNING id", Long.class, "NCC " + tag);
        product = jdbc.queryForObject("INSERT INTO products(sku,name,unit,sale_price) VALUES (?,?,'binh',1) RETURNING id",
                Long.class, "LOT-" + tag, "Nước " + tag);
        lot = "L-" + tag;
    }

    private PurchaseReceiptRequest request(LocalDate expiresOn) {
        return new PurchaseReceiptRequest(supplier, Instant.now(), null, List.of(new PurchaseItemRequest(
                product, lot, null, expiresOn, 10, 10, new BigDecimal("5000"))));
    }

    private LocalDate storedExpiry() {
        return jdbc.queryForObject("SELECT expires_on FROM product_batches WHERE product_id = ? AND lot_code = ?",
                LocalDate.class, product, lot);
    }

    @Test
    void draftCanFixAMistypedExpiryUntilTheLotHasStock() {
        LocalDate typo = LocalDate.now().plusDays(30);
        LocalDate fixed = LocalDate.now().plusYears(1);
        long draft = receipts.create(request(typo), user).id();

        receipts.update(draft, request(fixed));
        assertThat(storedExpiry()).isEqualTo(fixed);
        receipts.confirm(draft, user);

        // Lô đã có hàng: phiếu khác không được đổi ngày của lô.
        long other = receipts.create(request(fixed), user).id();
        assertThatThrownBy(() -> receipts.update(other, request(typo)))
                .isInstanceOf(BadRequestException.class).hasMessageContaining("đã tồn tại");
        assertThat(storedExpiry()).isEqualTo(fixed);
    }

    @Test
    void cancelledDraftDoesNotLockTheLotToItsWrongDates() {
        LocalDate typo = LocalDate.now().plusDays(30);
        LocalDate fixed = LocalDate.now().plusYears(1);
        receipts.cancel(receipts.create(request(typo), user).id());

        long next = receipts.create(request(fixed), user).id();
        assertThat(storedExpiry()).isEqualTo(fixed);
        assertThat(receipts.confirm(next, user).items()).singleElement()
                .satisfies(item -> assertThat(item.expiresOn()).isEqualTo(fixed));
    }
}
