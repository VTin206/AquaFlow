package com.aquaflow.customer.order.application;

import com.aquaflow.customer.order.api.dto.OrderResponse;
import com.aquaflow.customer.order.domain.FulfillmentType;
import com.aquaflow.customer.order.domain.OrderStatus;
import com.aquaflow.customer.order.domain.PaymentMethod;
import com.aquaflow.customer.order.repository.OrderQueryRepository;
import com.aquaflow.customer.order.repository.OrderQueryRepository.EmailDetails;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.task.TaskRejectedException;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.transaction.event.TransactionalEventListener;

import java.math.BigDecimal;
import java.text.NumberFormat;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Locale;
import java.util.concurrent.Executor;

class OrderEmail {
    private static final Logger log = LoggerFactory.getLogger(OrderEmail.class);
    private static final DateTimeFormatter DELIVERY_TIME = DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm")
            .withZone(ZoneId.of("Asia/Ho_Chi_Minh"));
    private final OrderQueryRepository orders;
    private final JavaMailSender sender;
    private final String from;
    private final Executor executor;

    OrderEmail(OrderQueryRepository orders, JavaMailSender sender, String from, Executor executor) {
        this.orders = orders;
        this.sender = sender;
        this.from = from;
        this.executor = executor;
    }

    // Chỉ xếp hàng sau khi cả đơn hàng và đơn nháp chat (nếu có) đã được lưu thành công.
    @TransactionalEventListener
    public void onOrderPlaced(OrderService.OrderPlaced event) {
        var order = event.order();
        try {
            executor.execute(() -> send(order));
        } catch (TaskRejectedException rejected) {
            log.warn("Order email queue full for order {}", order.id());
        }
    }

    private void send(OrderResponse order) {
        try {
            orders.emailDetails(order.id(), order.createdBy()).ifPresent(details -> {
                var message = new SimpleMailMessage();
                message.setFrom(from);
                message.setTo(details.recipient());
                message.setSubject("AquaFlow - Đã nhận đơn hàng " + order.orderCode());
                message.setText(body(order, details));
                sender.send(message);
            });
        } catch (RuntimeException failure) {
            // Lỗi SMTP có thể chứa địa chỉ email. Chỉ ghi mã nội bộ và loại lỗi.
            log.warn("Order email failed for order {} ({})", order.id(), failure.getClass().getSimpleName());
        }
    }

    private static String body(OrderResponse order, EmailDetails details) {
        var text = new StringBuilder("Cảm ơn bạn đã đặt hàng tại AquaFlow.\n\n")
                .append("Mã đơn hàng: ").append(order.orderCode()).append("\n")
                .append("Trạng thái: ").append(order.status() == OrderStatus.CONFIRMED
                        ? "Đã xác nhận" : "Chờ cửa hàng xác nhận").append("\n\n");
        for (var item : order.items()) {
            String name = details.productNames().getOrDefault(item.productId(), "Sản phẩm #" + item.productId());
            text.append("- ").append(name).append(" × ").append(item.quantity())
                    .append(" = ").append(money(item.lineTotal())).append("\n");
        }
        text.append("\nTiền hàng: ").append(money(order.subtotal()))
                .append("\nPhí giao: ").append(money(order.deliveryFee()));
        if (order.discountAmount().signum() > 0) {
            text.append("\nGiảm giá: ").append(money(order.discountAmount()));
        }
        text.append("\nTổng cộng: ").append(money(order.total())).append("\n");
        if (order.paymentMethod() != null) {
            text.append("Thanh toán: ").append(order.paymentMethod() == PaymentMethod.TRANSFER
                    ? "Chuyển khoản" : "Trả khi nhận hàng").append("\n");
        }
        if (order.fulfillmentType() == FulfillmentType.DELIVERY) {
            text.append("\nNgười nhận: ").append(order.recipientName())
                    .append("\nĐịa chỉ giao: ").append(order.deliveryAddress());
            if (order.deliveryArea() != null && !order.deliveryArea().isBlank()) {
                text.append(", ").append(order.deliveryArea());
            }
            if (order.requestedDeliveryAt() != null) {
                text.append("\nThời gian giao dự kiến: ").append(DELIVERY_TIME.format(order.requestedDeliveryAt()));
                if (order.requestedDeliveryUntil() != null) {
                    text.append(" – ").append(DELIVERY_TIME.format(order.requestedDeliveryUntil()));
                }
            }
        } else {
            text.append("\nNhận hàng tại cửa hàng.");
        }
        return text.append("\n\nBạn có thể theo dõi đơn hàng trong mục Đơn hàng của tôi trên AquaFlow.").toString();
    }

    private static String money(BigDecimal amount) {
        return NumberFormat.getNumberInstance(Locale.forLanguageTag("vi-VN")).format(amount) + " ₫";
    }
}
