package com.aquaflow.messageorder.application;

import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.util.List;

public interface OrderMessageParser {
    ParsedMessage parse(String message);

    record ParsedMessage(
            List<RequestedItem> items,
            String recipientName,
            String recipientPhone,
            String deliveryAddress,
            String deliveryArea,
            OffsetDateTime requestedAt,
            OffsetDateTime requestedUntil,
            String note,
            LocalTime startTime,
            LocalTime endTime) {
        public ParsedMessage(
                List<RequestedItem> items,
                String recipientName,
                String recipientPhone,
                String deliveryAddress,
                String deliveryArea,
                OffsetDateTime requestedAt,
                OffsetDateTime requestedUntil,
                String note) {
            this(
                    items,
                    recipientName,
                    recipientPhone,
                    deliveryAddress,
                    deliveryArea,
                    requestedAt,
                    requestedUntil,
                    note,
                    null,
                    null);
        }
    }

    record RequestedItem(String productText, int quantity) {}
}
