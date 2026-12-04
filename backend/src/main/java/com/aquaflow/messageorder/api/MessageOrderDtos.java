package com.aquaflow.messageorder.api;

import jakarta.validation.Valid;
import jakarta.validation.constraints.*;

import java.time.OffsetDateTime;
import java.util.List;

public final class MessageOrderDtos {
    private MessageOrderDtos() {}

    public record SendMessageRequest(@NotBlank @Size(max = 2000) String content) {}

    public record MessageResponse(
            Long id, String direction, String content, OffsetDateTime createdAt) {}

    public record DraftItem(
            Long productId,
            String productName,
            int quantity,
            java.math.BigDecimal unitPrice,
            java.math.BigDecimal lineTotal) {}

    public record DraftResponse(
            Long id,
            String channel,
            String status,
            String recipientName,
            String recipientPhone,
            String deliveryAddress,
            String deliveryArea,
            OffsetDateTime requestedDeliveryAt,
            OffsetDateTime requestedDeliveryUntil,
            String note,
            boolean phoneVerified,
            Long confirmedOrderId,
            OffsetDateTime expiresAt,
            OffsetDateTime updatedAt,
            List<DraftItem> items,
            java.math.BigDecimal subtotal,
            List<String> missingInformation,
            List<String> productQuestions) {}

    public record DraftItemUpdate(
            @NotNull @Positive Long productId, @NotNull @Positive @Max(1000) Integer quantity) {}

    public record UpdateDraftRequest(
            @Size(max = 150) String recipientName,
            @Pattern(regexp = "^(?:0[0-9]{9,10}|\\+84[0-9]{9,10})$") String recipientPhone,
            @Size(max = 1000) String deliveryAddress,
            @Size(max = 150) String deliveryArea,
            OffsetDateTime requestedDeliveryAt,
            OffsetDateTime requestedDeliveryUntil,
            @Size(max = 500) String note,
            @NotNull @Size(max = 20) List<@NotNull @Valid DraftItemUpdate> items) {}

    public record ConfirmResponse(
            DraftResponse draft, com.aquaflow.customer.order.api.dto.OrderResponse order) {}

    public record ConfirmDraftRequest(
            @NotNull OffsetDateTime updatedAt,
            @NotNull @PositiveOrZero java.math.BigDecimal subtotal) {}

    @com.fasterxml.jackson.annotation.JsonIgnoreProperties(ignoreUnknown = true)
    public record ZaloWebhook(String event_name, ZaloSender sender, ZaloMessage message) {}

    @com.fasterxml.jackson.annotation.JsonIgnoreProperties(ignoreUnknown = true)
    public record ZaloSender(String id) {}

    @com.fasterxml.jackson.annotation.JsonIgnoreProperties(ignoreUnknown = true)
    public record ZaloMessage(String msg_id, String text) {}
}
