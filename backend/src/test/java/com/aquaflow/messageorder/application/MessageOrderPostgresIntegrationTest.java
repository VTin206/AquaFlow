package com.aquaflow.messageorder.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.aquaflow.messageorder.api.MessageOrderDtos.ConfirmDraftRequest;
import com.aquaflow.messageorder.api.MessageOrderDtos.DraftItemUpdate;
import com.aquaflow.messageorder.api.MessageOrderDtos.UpdateDraftRequest;
import com.aquaflow.shared.api.ConflictException;
import com.aquaflow.shared.api.NotFoundException;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

@EnabledIfEnvironmentVariable(named = "DB_URL", matches = ".+")
@SpringBootTest(
        properties = {
            "app.jwt.secret=test-test-test-test-test-test-test-test",
            "app.message-order.zalo.mode=mock",
            "app.message-order.zalo.mock-verification-code=483151"
        })
class MessageOrderPostgresIntegrationTest {
    @Autowired JdbcTemplate jdbc;
    @Autowired MessageOrderService service;
    private final List<Long> users = new ArrayList<>();
    private final List<Long> customers = new ArrayList<>();
    private final String productName = "Aqua" + UUID.randomUUID().toString().substring(0, 8);
    private final String zalo = UUID.randomUUID().toString();
    private Long productId;
    private Long batchId;
    private Long userId;

    @BeforeEach
    void setup() {
        userId = createCustomer(null);
        productId =
                jdbc.queryForObject(
                        """
                        INSERT INTO products (sku, name, unit, sale_price) VALUES (?, ?, 'chai', 10000) RETURNING id
                        """,
                        Long.class,
                        productName,
                        productName);
        batchId =
                jdbc.queryForObject(
                        """
                        INSERT INTO product_batches (product_id, lot_code, expires_on)
                        VALUES (?, 'message-order-test', current_date + 365) RETURNING id
                        """,
                        Long.class,
                        productId);
        jdbc.update("INSERT INTO inventory_balances (batch_id, on_hand) VALUES (?, 20)", batchId);
    }

    @AfterEach
    void clean() {
        if (productId == null) return;
        List<Long> orders =
                jdbc.queryForList(
                        "SELECT order_id FROM order_items WHERE product_id = ?",
                        Long.class,
                        productId);
        jdbc.update("DELETE FROM order_drafts WHERE external_user_id = ?", zalo);
        jdbc.update("DELETE FROM chat_messages WHERE external_user_id = ?", zalo);
        jdbc.update("DELETE FROM customer_channels WHERE external_user_id = ?", zalo);
        for (Long customer : customers) {
            jdbc.update("DELETE FROM order_drafts WHERE customer_id = ?", customer);
            jdbc.update("DELETE FROM chat_messages WHERE customer_id = ?", customer);
        }
        for (Long order : orders) {
            jdbc.update(
                    "DELETE FROM stock_reservations WHERE order_item_id IN (SELECT id FROM"
                        + " order_items WHERE order_id = ?)",
                    order);
            jdbc.update("DELETE FROM order_items WHERE order_id = ?", order);
            jdbc.update("DELETE FROM orders WHERE id = ?", order);
        }
        jdbc.update("DELETE FROM inventory_balances WHERE batch_id = ?", batchId);
        jdbc.update("DELETE FROM product_batches WHERE id = ?", batchId);
        jdbc.update("DELETE FROM products WHERE id = ?", productId);
        customers.forEach(id -> jdbc.update("DELETE FROM customers WHERE id = ?", id));
        users.forEach(id -> jdbc.update("DELETE FROM users WHERE id = ?", id));
    }

    @Test
    void remembersDeliveryTimeAcrossSeparateDatabaseTransactions() {
        service.sendWebsite(userId, "Đặt 2 " + productName);
        var draft = service.websiteDrafts(userId).getFirst();
        service.updateWebsiteDraft(draft.id(), userId, new UpdateDraftRequest(
                "Lan", "0901234567", "12 Lê Lợi", "Phường Bến Thành", null, null, null,
                List.of(new DraftItemUpdate(productId, 2))));
        service.sendWebsite(userId, "Giao từ 09:00-11:00");
        var partial = service.getWebsiteDraft(draft.id(), userId);
        assertThat(partial.requestedDeliveryAt()).isNull();
        assertThat(partial.missingInformation()).contains("ngày giao");
        var date = java.time.LocalDate.now(MessageOrderService.SHOP_OFFSET).plusDays(1);
        service.sendWebsite(userId, "Giao ngày " + date);
        var complete = service.getWebsiteDraft(draft.id(), userId);
        assertThat(complete.status()).isEqualTo("READY");
        assertThat(complete.requestedDeliveryAt().toInstant())
                .isEqualTo(date.atTime(9, 0).toInstant(MessageOrderService.SHOP_OFFSET));
        assertThat(complete.requestedDeliveryUntil().toInstant())
                .isEqualTo(date.atTime(11, 0).toInstant(MessageOrderService.SHOP_OFFSET));
    }

    @Test
    void editsTheSameProductAndConfirmsExactlyOnceAcrossConcurrentTransactions() throws Exception {
        service.sendWebsite(userId, "Đặt 2 " + productName);
        var initial = service.websiteDrafts(userId).getFirst();
        assertThat(initial.status()).isEqualTo("NEEDS_INFO");
        assertThat(initial.items()).hasSize(1);
        assertThat(reserved()).isZero();
        assertThat(orderCount()).isZero();
        var from = OffsetDateTime.now(MessageOrderService.SHOP_OFFSET).plusDays(1).withHour(9);
        var draft =
                service.updateWebsiteDraft(
                        initial.id(),
                        userId,
                        new UpdateDraftRequest(
                                "Lan",
                                "0901234567",
                                "12 Lê Lợi",
                                "Phường Bến Thành",
                                from,
                                from.plusHours(2),
                                null,
                                List.of(new DraftItemUpdate(productId, 3))));
        assertThat(draft.status()).isEqualTo("READY");
        assertThat(service.getWebsiteDraft(draft.id(), userId).items().getFirst().quantity())
                .isEqualTo(3);
        assertThatThrownBy(() -> service.getWebsiteDraft(draft.id(), createCustomer(null)))
                .isInstanceOf(NotFoundException.class);
        assertThat(reserved()).isZero();
        var staleReview = new ConfirmDraftRequest(initial.updatedAt(), initial.subtotal());
        assertThatThrownBy(() -> service.confirmWebsiteDraft(draft.id(), userId, staleReview))
                .isInstanceOf(ConflictException.class);
        var review = new ConfirmDraftRequest(draft.updatedAt(), draft.subtotal());

        CountDownLatch start = new CountDownLatch(1);
        try (var pool = Executors.newFixedThreadPool(2)) {
            var first =
                    pool.submit(
                            () -> {
                                start.await();
                                return service.confirmWebsiteDraft(draft.id(), userId, review);
                            });
            var second =
                    pool.submit(
                            () -> {
                                start.await();
                                return service.confirmWebsiteDraft(draft.id(), userId, review);
                            });
            start.countDown();
            var firstOrder = first.get(10, TimeUnit.SECONDS).order();
            assertThat(firstOrder.channel().name()).isEqualTo("MESSAGE");
            assertThat(firstOrder.status().name()).isEqualTo("CONFIRMED");
            assertThat(second.get(10, TimeUnit.SECONDS).order().id()).isEqualTo(firstOrder.id());
        }
        assertThat(orderCount()).isEqualTo(1);
        assertThat(reserved()).isEqualTo(3);
    }

    @Autowired com.aquaflow.workspace.repository.StoreSettingsRepository storeSettings;

    @Test
    void chatOrderPaysTheSameDeliveryFeeAsTheWebCheckoutForTheSavedFloor() {
        jdbc.update("UPDATE products SET unit = 'binh' WHERE id = ?", productId);
        service.sendWebsite(userId, "Đặt 3 " + productName);
        var initial = service.websiteDrafts(userId).getFirst();
        var from = OffsetDateTime.now(MessageOrderService.SHOP_OFFSET).plusDays(1).withHour(9);
        var draft =
                service.updateWebsiteDraft(
                        initial.id(),
                        userId,
                        new UpdateDraftRequest(
                                "Lan",
                                "0901234567",
                                "12 Lê Lợi",
                                "Phường Bến Thành",
                                from,
                                from.plusHours(2),
                                null,
                                List.of(new DraftItemUpdate(productId, 3)),
                                2));
        BigDecimal expectedFee =
                com.aquaflow.customer.order.application.DeliveryPricing.calculate(
                                BigDecimal.ZERO, 3, 3, 2, storeSettings.deliveryFees())
                        .deliveryFee();
        assertThat(draft.stairFloor()).isEqualTo(2);
        assertThat(draft.deliveryFee()).isEqualByComparingTo(expectedFee);
        assertThat(draft.total()).isEqualByComparingTo(draft.subtotal().add(expectedFee));

        var wrongTotal =
                new ConfirmDraftRequest(draft.updatedAt(), draft.subtotal(), draft.subtotal());
        if (expectedFee.signum() > 0)
            assertThatThrownBy(() -> service.confirmWebsiteDraft(draft.id(), userId, wrongTotal))
                    .isInstanceOf(ConflictException.class);

        var order =
                service.confirmWebsiteDraft(
                                draft.id(),
                                userId,
                                new ConfirmDraftRequest(draft.updatedAt(), draft.subtotal(), draft.total()))
                        .order();
        assertThat(jdbc.queryForObject("SELECT delivery_fee FROM orders WHERE id = ?", BigDecimal.class, order.id()))
                .isEqualByComparingTo(expectedFee);
        assertThat(jdbc.queryForObject("SELECT stair_floor FROM orders WHERE id = ?", Integer.class, order.id()))
                .isEqualTo(2);
    }

    @Test
    void shortStockLeavesTheChatOrderWaitingForTheStoreAndExpiredDraftsAreRejected() {
        service.sendWebsite(userId, "Đặt 21 " + productName);
        var draft = service.websiteDrafts(userId).getFirst();
        var from = OffsetDateTime.now(MessageOrderService.SHOP_OFFSET).plusDays(1).withHour(9);
        service.updateWebsiteDraft(
                draft.id(),
                userId,
                new UpdateDraftRequest(
                        "Lan",
                        "0901234567",
                        "12 Lê Lợi",
                        "Phường Bến Thành",
                        from,
                        from.plusHours(2),
                        null,
                        List.of(new DraftItemUpdate(productId, 21))));
        // Kho chỉ còn 20: đơn vẫn được tạo nhưng chờ cửa hàng xác nhận, không giữ hàng.
        var order = service.confirmWebsiteDraft(draft.id(), userId, null).order();
        assertThat(order.status().name()).isEqualTo("PENDING");
        assertThat(orderCount()).isEqualTo(1);
        assertThat(reserved()).isZero();
        assertThat(service.getWebsiteDraft(draft.id(), userId).status()).isEqualTo("CONFIRMED");

        service.sendWebsite(userId, "Đặt 2 " + productName);
        var next = service.websiteDrafts(userId).getFirst();
        assertThat(next.id()).isNotEqualTo(draft.id());
        jdbc.update(
                "UPDATE order_drafts SET expires_at = now() - INTERVAL '1 minute' WHERE id = ?",
                next.id());
        assertThat(service.websiteDrafts(userId).getFirst().status()).isEqualTo("EXPIRED");
        assertThatThrownBy(() -> service.confirmWebsiteDraft(next.id(), userId, null))
                .isInstanceOf(ConflictException.class);
    }

    @Test
    void deduplicatesZaloAndRequiresPhoneVerificationBeforeCreatingAnOrder() {
        String message =
                "Đặt 2 "
                        + productName
                        + ", địa chỉ: 12 Lê Lợi, phường: Bến Thành, người nhận: Lan, "
                        + "0901234567, "
                        + OffsetDateTime.now(MessageOrderService.SHOP_OFFSET)
                                .plusDays(1)
                                .toLocalDate()
                        + " 09:00-11:00";
        assertThat(service.receiveZalo(zalo, message, zalo + "-initial")).hasSize(1);
        assertThat(service.receiveZalo(zalo, message, zalo + "-initial")).isEmpty();
        assertThat(
                        service.receiveZalo(zalo, "Xác nhận", zalo + "-before-phone")
                                .getFirst()
                                .content())
                .contains("xác minh");
        assertThat(orderCount()).isZero();
        service.receiveZalo(zalo, "Xác minh 0901234567", zalo + "-request");
        var summary = service.receiveZalo(zalo, "Xác minh 0901234567 483151", zalo + "-phone");
        assertThat(summary.getFirst().content()).contains(productName, "09:00", "11:00");
        assertThat(service.receiveZalo(zalo, "Xác nhận", zalo + "-confirm").getFirst().content())
                .contains("Đã tạo đơn");
        assertThat(service.receiveZalo(zalo, "Xác nhận", zalo + "-confirm")).isEmpty();
        assertThat(orderCount()).isEqualTo(1);
        assertThat(reserved()).isEqualTo(2);
        assertThat(
                        jdbc.queryForList(
                                "SELECT content FROM chat_messages WHERE external_user_id = ?",
                                String.class,
                                zalo))
                .noneMatch(text -> text.contains("483151"));
    }

    private Long createCustomer(String phone) {
        Long user =
                jdbc.queryForObject(
                        """
                        INSERT INTO users (role_id, full_name, email, password_hash)
                        SELECT id, 'Test Customer', ?, 'unused' FROM roles WHERE code = 'CUSTOMER' RETURNING id
                        """,
                        Long.class,
                        UUID.randomUUID() + "@example.test");
        users.add(user);
        customers.add(
                jdbc.queryForObject(
                        """
                        INSERT INTO customers (user_id, full_name, phone) VALUES (?, 'Test Customer', ?) RETURNING id
                        """,
                        Long.class,
                        user,
                        phone));
        return user;
    }

    private Integer reserved() {
        return jdbc.queryForObject(
                "SELECT reserved FROM inventory_balances WHERE batch_id = ?",
                Integer.class,
                batchId);
    }

    private Long orderCount() {
        return jdbc.queryForObject(
                "SELECT count(*) FROM order_items WHERE product_id = ?", Long.class, productId);
    }
}
