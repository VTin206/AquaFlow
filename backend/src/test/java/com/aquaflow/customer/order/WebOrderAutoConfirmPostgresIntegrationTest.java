package com.aquaflow.customer.order;

import com.aquaflow.customer.order.api.dto.GuestOrderCreateRequest;
import com.aquaflow.customer.order.api.dto.OrderCreateRequest;
import com.aquaflow.customer.order.api.dto.OrderItemRequest;
import com.aquaflow.customer.order.api.dto.OrderUpdateRequest;
import com.aquaflow.customer.order.application.OrderDispatchService;
import com.aquaflow.customer.order.application.OrderService;
import com.aquaflow.customer.order.domain.FulfillmentType;
import com.aquaflow.customer.order.domain.OrderChannel;
import com.aquaflow.customer.order.domain.OrderStatus;
import com.aquaflow.shared.api.ConflictException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Đơn web tự xác nhận và giữ hàng khi đủ hàng; thiếu hàng thì chờ nhân viên xác nhận. */
@SpringBootTest(properties = "app.jwt.secret=test-test-test-test-test-test-test-test")
@EnabledIfEnvironmentVariable(named = "DB_URL", matches = ".+")
@Transactional
class WebOrderAutoConfirmPostgresIntegrationTest {
    @Autowired OrderService orders;
    @Autowired com.aquaflow.workspace.repository.StoreSettingsRepository storeSettings;
    @Autowired com.aquaflow.payment.PaymentService payments;
    @Autowired JdbcTemplate jdbc;
    @Autowired jakarta.persistence.EntityManager entities;
    long productId, batchId;

    @BeforeEach void stock() {
        String tag = UUID.randomUUID().toString();
        productId = jdbc.queryForObject("INSERT INTO products(sku, name, unit, sale_price) VALUES (?, 'Nước 19L', 'Bình', 50000) RETURNING id",
                Long.class, "AUTO-" + tag);
        batchId = jdbc.queryForObject("INSERT INTO product_batches(product_id, lot_code, expires_on) VALUES (?, ?, ?) RETURNING id",
                Long.class, productId, tag, LocalDate.now().plusDays(90));
        jdbc.update("INSERT INTO inventory_balances(batch_id, on_hand, reserved) VALUES (?, 5, 0)", batchId);
    }

    long place(int quantity) {
        return orders.createForGuest(new GuestOrderCreateRequest("Khách", "0901234567", "12 Lê Lợi", "Phường Bến Thành",
                null, List.of(new OrderItemRequest(productId, quantity)), null)).id();
    }

    OrderStatus status(long id) {
        entities.flush();
        return OrderStatus.valueOf(jdbc.queryForObject("SELECT status FROM orders WHERE id = ?", String.class, id));
    }

    int reserved() {
        entities.flush(); // đọc bằng JDBC: ghi các thay đổi của Hibernate xuống trước
        return jdbc.queryForObject("SELECT reserved FROM inventory_balances WHERE batch_id = ?", Integer.class, batchId);
    }

    @Test void enoughStockConfirmsAndReservesRightAway() {
        long id = place(3);
        assertThat(status(id)).isEqualTo(OrderStatus.CONFIRMED);
        assertThat(reserved()).isEqualTo(3);
    }

    @Autowired OrderDispatchService dispatches;

    @Test void staffOrderConfirmsRightAwayAndACounterOrderIsHandedOverWithoutAPreparingStep() {
        long staff = jdbc.queryForObject("INSERT INTO users(role_id,full_name,email,password_hash) VALUES "
                + "((SELECT id FROM roles WHERE code='ADMIN'),'Thu ngân',?,'unused') RETURNING id", Long.class, UUID.randomUUID() + "@auto.test");
        java.util.function.IntFunction<OrderCreateRequest> counter = quantity -> new OrderCreateRequest(null, OrderChannel.COUNTER,
                FulfillmentType.COUNTER, "Khách", null, null, null, null, List.of(new OrderItemRequest(productId, quantity)), null);
        long enough = orders.createForStaff(counter.apply(3), staff).id();
        long tooMany = orders.createForStaff(counter.apply(3), staff).id(); // chỉ còn 2
        assertThat(status(enough)).isEqualTo(OrderStatus.CONFIRMED);
        assertThat(status(tooMany)).isEqualTo(OrderStatus.PENDING);
        assertThat(reserved()).isEqualTo(3);

        dispatches.create(enough, staff);
        assertThat(status(enough)).isEqualTo(OrderStatus.DELIVERED);
        assertThat(jdbc.queryForObject("SELECT on_hand FROM inventory_balances WHERE batch_id = ?", Integer.class, batchId)).isEqualTo(2);
        assertThatThrownBy(() -> dispatches.create(tooMany, staff)).isInstanceOf(ConflictException.class);
    }

    @Test void shortStockWaitsForTheStoreWithoutReservingAnything() {
        long first = place(4);
        long second = place(2); // chỉ còn 1
        assertThat(status(first)).isEqualTo(OrderStatus.CONFIRMED);
        assertThat(status(second)).isEqualTo(OrderStatus.PENDING);
        assertThat(reserved()).isEqualTo(4);
    }

    @Test void largeGuestOrderWaitsForTheStoreEvenWithEnoughStock() {
        jdbc.update("UPDATE inventory_balances SET on_hand = 100 WHERE batch_id = ?", batchId);
        long big = place(OrderService.GUEST_AUTO_CONFIRM_MAX_UNITS + 1);
        long atLimit = place(OrderService.GUEST_AUTO_CONFIRM_MAX_UNITS);
        assertThat(status(big)).isEqualTo(OrderStatus.PENDING);
        assertThat(status(atLimit)).isEqualTo(OrderStatus.CONFIRMED);
        // Chỉ đơn trong ngưỡng được giữ hàng; đơn lớn chờ nhân viên gọi khách xác nhận.
        assertThat(reserved()).isEqualTo(OrderService.GUEST_AUTO_CONFIRM_MAX_UNITS);
    }

    private java.math.BigDecimal fee(long units, int floor) {
        return com.aquaflow.customer.order.application.DeliveryPricing.calculate(java.math.BigDecimal.ZERO, units, units, floor,
                storeSettings.deliveryFees()).deliveryFee();
    }

    private OrderUpdateRequest edit(int quantity) {
        return new OrderUpdateRequest("Khách", "0901234567", "12 Lê Lợi", "Phường Bến Thành", null,
                List.of(new OrderItemRequest(productId, quantity)), "đổi số lượng");
    }

    private java.math.BigDecimal storedFee(long id) {
        entities.flush();
        return jdbc.queryForObject("SELECT delivery_fee FROM orders WHERE id = ?", java.math.BigDecimal.class, id);
    }

    @Test void editingAWebDeliveryOrderRecalculatesTheDeliveryFeeFromTheSavedFloor() {
        jdbc.update("UPDATE inventory_balances SET on_hand = 100 WHERE batch_id = ?", batchId);
        long id = orders.createForGuest(new GuestOrderCreateRequest("Khách", "0901234567", "12 Lê Lợi", "Phường Bến Thành",
                null, List.of(new OrderItemRequest(productId, 1)), null, 3, null)).id();
        entities.flush();
        assertThat(jdbc.queryForObject("SELECT stair_floor FROM orders WHERE id = ?", Integer.class, id)).isEqualTo(3);
        assertThat(storedFee(id)).isEqualByComparingTo(fee(1, 3));

        // Thêm bình: phí thang bộ tăng theo số bình, và đủ số bình thì không còn phí đơn nhỏ.
        int many = Math.max(4, storeSettings.deliveryFees().freeFromUnits());
        orders.updatePending(id, edit(many));
        assertThat(storedFee(id)).isEqualByComparingTo(fee(many, 3));
        assertThat(jdbc.queryForObject("SELECT subtotal FROM orders WHERE id = ?", java.math.BigDecimal.class, id))
                .isEqualByComparingTo(java.math.BigDecimal.valueOf(50000L * many));
    }

    @Test void editingAnOldWebOrderWithoutAFloorKeepsItsDeliveryFee() {
        long id = place(2);
        entities.flush();
        jdbc.update("UPDATE orders SET stair_floor = NULL, delivery_fee = 12345 WHERE id = ?", id);
        entities.clear();

        orders.updatePending(id, edit(3));

        assertThat(storedFee(id)).isEqualByComparingTo("12345");
    }

    @Test void editingAConfirmedOrderMovesTheReservationAndRollsBackWhenShort() {
        long id = place(2);
        var edit = (java.util.function.IntFunction<OrderUpdateRequest>) quantity -> new OrderUpdateRequest("Khách", "0901234567",
                "12 Lê Lợi", "Phường Bến Thành", null, List.of(new OrderItemRequest(productId, quantity)), "đổi số lượng");
        orders.updatePending(id, edit.apply(4));
        assertThat(status(id)).isEqualTo(OrderStatus.CONFIRMED);
        assertThat(reserved()).isEqualTo(4);
        assertThat(jdbc.queryForObject("SELECT SUM(quantity) FROM order_items WHERE order_id = ?", Integer.class, id)).isEqualTo(4);

        assertThatThrownBy(() -> orders.updatePending(id, edit.apply(9))).isInstanceOf(ConflictException.class);
    }

    @Test void customerCannotCancelAPaidOrderAndTheStockStaysReserved() {
        long customer = jdbc.queryForObject("INSERT INTO customers(full_name) VALUES ('Khách') RETURNING id", Long.class);
        long cashier = jdbc.queryForObject("INSERT INTO users(role_id,full_name,email,password_hash) VALUES "
                + "((SELECT id FROM roles WHERE code='SALES_STAFF'),'Thu ngân',?,'unused') RETURNING id",
                Long.class, "cashier-" + UUID.randomUUID() + "@test");
        long id = place(3);
        entities.flush();
        jdbc.update("UPDATE orders SET customer_id = ? WHERE id = ?", customer, id);
        entities.clear();
        payments.create(id, cashier, new com.aquaflow.payment.PaymentDtos.Create(UUID.randomUUID(),
                new java.math.BigDecimal("50000"), "IN", "BANK_TRANSFER", null, null));

        assertThatThrownBy(() -> orders.cancelForCustomer(id, customer))
                .isInstanceOf(ConflictException.class)
                .hasMessageContaining("gọi cửa hàng");
        assertThat(status(id)).isEqualTo(OrderStatus.CONFIRMED);
        assertThat(reserved()).isEqualTo(3);
    }

    @Test void customerCancellingAConfirmedOrderReleasesTheStock() {
        long customer = jdbc.queryForObject("INSERT INTO customers(full_name) VALUES ('Khách') RETURNING id", Long.class);
        long id = place(3);
        entities.flush();
        jdbc.update("UPDATE orders SET customer_id = ? WHERE id = ?", customer, id);
        entities.clear();
        assertThat(orders.cancelForCustomer(id, customer).status()).isEqualTo(OrderStatus.CANCELLED);
        assertThat(reserved()).isZero();
    }
}
