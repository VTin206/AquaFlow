package com.aquaflow.customer.order;

import com.aquaflow.customer.order.api.dto.GuestOrderCreateRequest;
import com.aquaflow.customer.order.api.dto.OrderCreateRequest;
import com.aquaflow.customer.order.api.dto.OrderItemRequest;
import com.aquaflow.customer.order.application.OrderService;
import com.aquaflow.customer.order.domain.FulfillmentType;
import com.aquaflow.customer.order.domain.OrderChannel;
import com.aquaflow.customer.order.domain.OrderStatus;
import com.aquaflow.customer.order.repository.OrderQueryRepository;
import com.aquaflow.messageorder.api.MessageOrderDtos.ConfirmDraftRequest;
import com.aquaflow.messageorder.api.MessageOrderDtos.DraftItemUpdate;
import com.aquaflow.messageorder.api.MessageOrderDtos.UpdateDraftRequest;
import com.aquaflow.messageorder.application.MessageOrderService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mail.MailSendException;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.text.NumberFormat;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

@SpringBootTest(properties = {
        "app.jwt.secret=test-test-test-test-test-test-test-test",
        "app.order-email.enabled=true",
        "app.order-email.from=store@example.test"
})
@EnabledIfEnvironmentVariable(named = "DB_URL", matches = ".+")
class OrderEmailPostgresIntegrationTest {
    @Autowired OrderService orders;
    @Autowired OrderQueryRepository orderQueries;
    @Autowired MessageOrderService chat;
    @Autowired TransactionTemplate transactions;
    @Autowired JdbcTemplate jdbc;
    @MockitoBean JavaMailSender sender;

    private final String product = "Aqua" + UUID.randomUUID().toString().substring(0, 8);
    private final String email = UUID.randomUUID() + "@example.test";
    private Long userId, customerId, productId, batchId;

    @BeforeEach
    void setup() {
        userId = jdbc.queryForObject("""
                INSERT INTO users(role_id, full_name, email, password_hash)
                SELECT id, 'Khách hàng', ?, 'unused' FROM roles WHERE code = 'CUSTOMER' RETURNING id
                """, Long.class, email);
        customerId = jdbc.queryForObject("""
                INSERT INTO customers(user_id, full_name) VALUES (?, 'Khách hàng') RETURNING id
                """, Long.class, userId);
        productId = jdbc.queryForObject("""
                INSERT INTO products(sku, name, unit, sale_price) VALUES (?, ?, 'Bình', 50000) RETURNING id
                """, Long.class, product, product);
        batchId = jdbc.queryForObject("""
                INSERT INTO product_batches(product_id, lot_code, expires_on)
                VALUES (?, ?, current_date + 90) RETURNING id
                """, Long.class, productId, product);
        jdbc.update("INSERT INTO inventory_balances(batch_id, on_hand) VALUES (?, 5)", batchId);
    }

    @AfterEach
    void clean() {
        jdbc.update("DELETE FROM order_drafts WHERE customer_id = ?", customerId);
        jdbc.update("DELETE FROM chat_messages WHERE customer_id = ?", customerId);
        var ids = jdbc.queryForList("SELECT order_id FROM order_items WHERE product_id = ?", Long.class, productId);
        for (Long id : ids) {
            jdbc.update("DELETE FROM stock_reservations WHERE order_item_id IN (SELECT id FROM order_items WHERE order_id = ?)", id);
            jdbc.update("DELETE FROM order_items WHERE order_id = ?", id);
            jdbc.update("DELETE FROM orders WHERE id = ?", id);
        }
        jdbc.update("DELETE FROM inventory_balances WHERE batch_id = ?", batchId);
        jdbc.update("DELETE FROM product_batches WHERE id = ?", batchId);
        jdbc.update("DELETE FROM products WHERE id = ?", productId);
        jdbc.update("DELETE FROM customers WHERE id = ?", customerId);
        jdbc.update("DELETE FROM users WHERE id = ?", userId);
    }

    private OrderCreateRequest checkout(int quantity) {
        return new OrderCreateRequest(null, OrderChannel.WEB, FulfillmentType.DELIVERY,
                "Lan", "0901234567", "12 Lê Lợi", "Phường Bến Thành", null,
                List.of(new OrderItemRequest(productId, quantity)), null);
    }

    private SimpleMailMessage sentMail() {
        var message = ArgumentCaptor.forClass(SimpleMailMessage.class);
        verify(sender, timeout(5000)).send(message.capture());
        assertThat(message.getValue().getTo()).containsExactly(email);
        return message.getValue();
    }

    @Test
    void sendsWebOrderToAccountOwnerOnlyAfterCommit() {
        var order = transactions.execute(status -> {
            var created = orders.createForCustomer(checkout(2), customerId, userId);
            verifyNoInteractions(sender);
            return created;
        });
        assertThat(order.status()).isEqualTo(OrderStatus.CONFIRMED);
        var mail = sentMail();
        assertThat(mail.getFrom()).isEqualTo("store@example.test");
        assertThat(mail.getSubject()).contains(order.orderCode());
        assertThat(mail.getText()).contains(order.orderCode(), "Đã xác nhận", product + " × 2 = 100.000 ₫",
                "Phí giao: " + money(order.deliveryFee()), "Tổng cộng: " + money(order.total()),
                "Trả khi nhận hàng", "Lan", "12 Lê Lợi", "Phường Bến Thành")
                .doesNotContain(order.trackingToken());
    }

    private String money(java.math.BigDecimal value) {
        return NumberFormat.getNumberInstance(Locale.forLanguageTag("vi-VN")).format(value) + " ₫";
    }

    @Test
    void refusesEmailWhenAccountDoesNotOwnOrder() {
        transactions.executeWithoutResult(status -> {
            var order = orders.createForCustomer(checkout(1), customerId, userId);
            assertThat(orderQueries.emailDetails(order.id(), userId + 1)).isEmpty();
            jdbc.update("UPDATE customers SET user_id = NULL WHERE id = ?", customerId);
            assertThat(orderQueries.emailDetails(order.id(), userId)).isEmpty();
            status.setRollbackOnly();
        });
        verifyNoInteractions(sender);
    }

    @Test
    void pendingOrderDoesNotClaimConfirmation() {
        var order = orders.createForCustomer(checkout(6), customerId, userId);
        assertThat(order.status()).isEqualTo(OrderStatus.PENDING);
        assertThat(sentMail().getText()).contains(order.orderCode(), "Chờ cửa hàng xác nhận")
                .doesNotContain("Đã xác nhận");
    }

    @Test
    void chatSendsOnceOnConfirmationEvenWhenCustomerRetries() {
        chat.sendWebsite(userId, "Đặt 2 " + product);
        var draft = chat.websiteDrafts(userId).getFirst();
        var start = OffsetDateTime.now(ZoneOffset.ofHours(7)).plusDays(1).withHour(9).withMinute(0).withSecond(0).withNano(0);
        var ready = chat.updateWebsiteDraft(draft.id(), userId, new UpdateDraftRequest(
                "Lan", "0901234567", "12 Lê Lợi", "Phường Bến Thành", start, start.plusHours(2), null,
                List.of(new DraftItemUpdate(productId, 2))));
        verifyNoInteractions(sender);
        var review = new ConfirmDraftRequest(ready.updatedAt(), ready.subtotal());
        var order = chat.confirmWebsiteDraft(draft.id(), userId, review).order();
        assertThat(chat.confirmWebsiteDraft(draft.id(), userId, review).order().id()).isEqualTo(order.id());
        assertThat(sentMail().getText()).contains(order.orderCode(), product, "09:00", "11:00");
        verify(sender, after(300).times(1)).send(any(SimpleMailMessage.class));
    }

    @Test
    void skipsRolledBackAndGuestOrders() {
        transactions.executeWithoutResult(status -> {
            orders.createForCustomer(checkout(1), customerId, userId);
            status.setRollbackOnly();
        });
        orders.createForGuest(new GuestOrderCreateRequest("Khách", "0901234567", "12 Lê Lợi",
                "Phường Bến Thành", null, List.of(new OrderItemRequest(productId, 1)), null));
        verify(sender, after(300).never()).send(any(SimpleMailMessage.class));
    }

    @Test
    void mailFailureDoesNotUndoOrder() {
        doThrow(new MailSendException("SMTP unavailable")).when(sender).send(any(SimpleMailMessage.class));
        var order = orders.createForCustomer(checkout(1), customerId, userId);
        sentMail();
        assertThat(orders.findById(order.id())).isPresent();
    }
}
