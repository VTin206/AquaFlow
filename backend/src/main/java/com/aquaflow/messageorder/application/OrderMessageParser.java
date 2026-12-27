package com.aquaflow.messageorder.application;

import com.fasterxml.jackson.annotation.JsonIgnore;

import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.util.List;

public interface OrderMessageParser {
    int MAX_ITEMS = 20;
    String STAIR_FLOOR_QUESTION = "Số tầng đi thang bộ phải từ 0 đến 30.";

    ParsedMessage parse(String message);

    /** Phân tích có thêm ngữ cảnh hội thoại. Bộ phân tích không dùng ngữ cảnh thì chỉ đọc tin nhắn. */
    default ParsedMessage parse(String message, ParseContext context) {
        return parse(message);
    }

    /**
     * Những gì bộ phân tích cần để hiểu câu trả lời ngắn như "loại 500ml". Không chứa tên, số điện
     * thoại hay địa chỉ đã lưu trong nháp.
     */
    record ParseContext(
            List<CatalogProduct> catalog,
            List<DraftLine> draftItems,
            List<String> openQuestions,
            String lastShopMessage) {
        static final ParseContext EMPTY = new ParseContext(List.of(), List.of(), List.of(), null);
    }

    record CatalogProduct(long id, String name, String unit) {}

    record DraftLine(long productId, int quantity) {}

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
            List<String> itemQuestions,
            @JsonIgnore List<Topic> topics,
            @JsonIgnore List<Long> askedProductIds) {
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
                LocalTime endTime,
                boolean replaceItems,
                Integer stairFloor,
                boolean invalidPhone,
                boolean invalidTime,
                List<String> itemQuestions) {
            this(items, recipientName, recipientPhone, deliveryAddress, deliveryArea, requestedAt,
                    requestedUntil, note, startTime, endTime, replaceItems, stairFloor, invalidPhone,
                    invalidTime, itemQuestions, List.of(), List.of());
        }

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

    /** Điều khách hỏi cửa hàng. Bộ phân tích chỉ nhận ra chủ đề; câu trả lời lấy từ dữ liệu cửa hàng. */
    enum Topic { BRANDS, PRODUCTS, OTHER }

    /**
     * @param productIds các sản phẩm trong danh mục mà bộ phân tích cho là khớp; rỗng khi không rõ. Chỉ
     *     dùng nội bộ, không trả ra API.
     */
    record RequestedItem(
            String productText, int quantity, ItemAction action, @JsonIgnore List<Long> productIds) {
        public RequestedItem(String productText, int quantity) {
            this(productText, quantity, ItemAction.SET);
        }

        public RequestedItem(String productText, int quantity, ItemAction action) {
            this(productText, quantity, action, List.of());
        }
    }
}
