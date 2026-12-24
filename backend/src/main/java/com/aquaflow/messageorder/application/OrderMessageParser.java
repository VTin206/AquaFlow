package com.aquaflow.messageorder.application;

import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.util.List;

public interface OrderMessageParser {
    int MAX_ITEMS = 20;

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
            LocalTime endTime,
            boolean replaceItems,
            Integer stairFloor,
            boolean invalidPhone,
            boolean invalidTime,
            List<String> itemQuestions) {
        public ParsedMessage(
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
            this(items, recipientName, recipientPhone, deliveryAddress, deliveryArea, requestedAt,
                    requestedUntil, note, startTime, endTime, false, null, false, false, List.of());
        }

        public ParsedMessage(
                List<RequestedItem> items,
                String recipientName,
                String recipientPhone,
                String deliveryAddress,
                String deliveryArea,
                OffsetDateTime requestedAt,
                OffsetDateTime requestedUntil,
                String note) {
            this(items, recipientName, recipientPhone, deliveryAddress, deliveryArea, requestedAt,
                    requestedUntil, note, null, null);
        }
    }

    enum ItemAction { SET, ADD, REMOVE, SUBTRACT }

    record RequestedItem(String productText, int quantity, ItemAction action) {
        public RequestedItem(String productText, int quantity) {
            this(productText, quantity, ItemAction.SET);
        }
    }
}
