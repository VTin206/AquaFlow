package com.aquaflow.customer.order.domain;

import org.springframework.test.util.ReflectionTestUtils;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.OffsetDateTime;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class OrderDomainTest {

    @Test
    void calculatesTotalFromSubtotalDiscountAndDeliveryFee() {
        Order order = createOrder();

        order.updateAmounts(
                new BigDecimal("250.00"),
                new BigDecimal("20.00"),
                new BigDecimal("10.00"));

        assertThat(order.getTotal())
                .isEqualByComparingTo("240.00");
    }

    @Test
    void rejectsDiscountGreaterThanSubtotal() {
        Order order = createOrder();

        assertThatThrownBy(() -> order.updateAmounts(
                new BigDecimal("100.00"),
                new BigDecimal("120.00"),
                new BigDecimal("10.00")))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Discount amount cannot exceed subtotal");
    }

    @Test
    void rejectsNegativeDeliveryFee() {
        assertThatThrownBy(() -> new Order(
                "AF-1001",
                5L,
                7L,
                OrderChannel.WEB,
                FulfillmentType.DELIVERY,
                "Nguyen Van An",
                "0901234567",
                "123 Nguyen Trai",
                "Phường Chợ Quán",
                OffsetDateTime.parse("2027-01-15T09:00:00+07:00"),
                new BigDecimal("-1.00"),
                null))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Delivery fee cannot be negative");
    }

    @Test
    void acceptsDeliveryWindowAfterStartAndUpToTwelveHours() {
        Order order = createOrder();

        order.scheduleDeliveryUntil(OffsetDateTime.parse("2027-01-15T11:00:00+07:00"));

        assertThat(order.getRequestedDeliveryUntil()).isEqualTo(OffsetDateTime.parse("2027-01-15T11:00:00+07:00"));
        assertThat(DeliveryWindow.deadline(order.getRequestedDeliveryAt(), order.getRequestedDeliveryUntil()))
                .isEqualTo(order.getRequestedDeliveryUntil());
        order.scheduleDeliveryUntil(null);
        assertThat(order.getRequestedDeliveryUntil()).isNull();
    }

    @Test
    void rejectsDeliveryWindowEndingBeforeStartOrLongerThanTwelveHours() {
        Order order = createOrder();

        assertThatThrownBy(() -> order.scheduleDeliveryUntil(OffsetDateTime.parse("2027-01-15T09:00:00+07:00")))
                .isInstanceOf(com.aquaflow.shared.api.BadRequestException.class)
                .hasMessage("Khung giờ giao không hợp lệ");
        assertThatThrownBy(() -> order.scheduleDeliveryUntil(OffsetDateTime.parse("2027-01-15T21:30:00+07:00")))
                .isInstanceOf(com.aquaflow.shared.api.BadRequestException.class);
        assertThat(DeliveryWindow.isValid(null, OffsetDateTime.parse("2027-01-15T11:00:00+07:00"))).isFalse();
    }

    @Test
    void calculatesOrderItemLineTotal() {
        OrderItem item = new OrderItem(
                createOrder(),
                101L,
                3,
                new BigDecimal("125.50"));

        assertThat(item.getLineTotal())
                .isEqualByComparingTo("376.50");
    }

    @Test
    void rejectsNonPositiveOrderItemQuantity() {
        assertThatThrownBy(() -> new OrderItem(
                createOrder(),
                101L,
                0,
                new BigDecimal("125.50")))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Quantity must be greater than zero");
    }

    @Test
    void transitionToConfirmedUpdatesStatusAndTimestamp() {
        Order order = createOrder();

        order.transitionTo(OrderStatus.CONFIRMED);

        assertThat(order.getStatus()).isEqualTo(OrderStatus.CONFIRMED);
        assertThat(order.getConfirmedAt()).isNotNull();
        assertThat(order.getCancelledAt()).isNull();
    }

    @Test
    void transitionToCancelledUpdatesCancellationTimestamp() {
        Order order = createOrder();

        order.transitionTo(OrderStatus.CANCELLED);

        assertThat(order.getStatus()).isEqualTo(OrderStatus.CANCELLED);
        assertThat(order.getCancelledAt()).isNotNull();
    }

    @Test
    void transitionToRejectsInvalidTransition() {
        Order order = createOrder();

        order.transitionTo(OrderStatus.CONFIRMED);
        order.transitionTo(OrderStatus.PREPARING);

        assertThatThrownBy(() -> order.transitionTo(OrderStatus.PENDING))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage(
                        "Invalid order status transition from PREPARING to PENDING");
    }

    @Test
    void transitionToRejectsOutForDeliveryBecauseDispatchOwnsThatStep() {
        Order order = createOrder();
        order.transitionTo(OrderStatus.CONFIRMED);
        order.transitionTo(OrderStatus.PREPARING);

        assertThatThrownBy(() -> order.transitionTo(OrderStatus.OUT_FOR_DELIVERY))
                .isInstanceOf(InvalidOrderStatusTransitionException.class);
    }

    @Test
    void markDispatchedMovesPreparingDeliveryOrderToOutForDelivery() {
        Order order = createOrder();
        order.transitionTo(OrderStatus.CONFIRMED);
        order.transitionTo(OrderStatus.PREPARING);

        order.markDispatched();

        assertThat(order.getStatus())
                .isEqualTo(OrderStatus.OUT_FOR_DELIVERY);
    }

    @Test
    void confirmedDeliveryOrderMustBeOnATripBeforeItIsDispatched() {
        Order order = createOrder();
        order.transitionTo(OrderStatus.CONFIRMED);

        assertThatThrownBy(order::markDispatched)
                .isInstanceOf(com.aquaflow.shared.api.ConflictException.class);
        assertThat(order.getStatus()).isEqualTo(OrderStatus.CONFIRMED);
    }

    @Test
    void orderTakenOffATripGoesBackToConfirmed() {
        Order order = createOrder();
        order.transitionTo(OrderStatus.CONFIRMED);
        assertThatThrownBy(order::returnToConfirmed)
                .isInstanceOf(com.aquaflow.shared.api.ConflictException.class);

        order.transitionTo(OrderStatus.PREPARING);
        order.returnToConfirmed();

        assertThat(order.getStatus()).isEqualTo(OrderStatus.CONFIRMED);
    }

    private Order createOrder() {
        return new Order(
                "AF-1001",
                5L,
                7L,
                OrderChannel.WEB,
                FulfillmentType.DELIVERY,
                "Nguyen Van An",
                "0901234567",
                "123 Nguyen Trai",
                "Phường Chợ Quán",
                OffsetDateTime.parse("2027-01-15T09:00:00+07:00"),
                new BigDecimal("10.00"),
                "Order domain test");
    }

    @Test
    void prepareForRedeliveryClearsCancellationTimestamp() {
        Order order = createOrder();
        order.transitionTo(OrderStatus.CANCELLED);
        ReflectionTestUtils.setField(order, "deliveryFailed", true);

        assertThat(order.getCancelledAt()).isNotNull();

        order.prepareForRedelivery();

        assertThat(order.getStatus()).isEqualTo(OrderStatus.PREPARING);
        assertThat(order.getCancelledAt()).isNull();
    }

    @Test
    void cancelPreparedRedeliveryRestoresCancellationTimestamp() {
        Order order = createOrder();
        order.transitionTo(OrderStatus.CANCELLED);
        ReflectionTestUtils.setField(order, "deliveryFailed", true);

        order.prepareForRedelivery();
        assertThat(order.getCancelledAt()).isNull();

        order.cancelPreparedRedelivery();

        assertThat(order.getStatus()).isEqualTo(OrderStatus.CANCELLED);
        assertThat(order.getCancelledAt()).isNotNull();
    }
}
