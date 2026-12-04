package com.aquaflow.messageorder.application;

import org.springframework.stereotype.Component;

import java.time.*;
import java.util.*;
import java.util.regex.*;

/**
 * Deterministic parser provider. Replace this bean with a remote AI implementation without changing
 * workflow rules.
 */
@Component("messageOrderParserProvider")
public class MockOrderParserProvider implements OrderMessageParser {
    private static final Pattern ITEM =
            Pattern.compile(
                    "(?iu)(?:^|[,;\\n"
                        + "]\\s*|sửa sản phẩm\\s*:\\s*|(?:tôi muốn|mình muốn|cho"
                        + " tôi|mua|lấy|đặt|cho|thêm|và)\\s+)(\\d{1,4})(?![\\d:-])\\s+(?:x\\s*)?(?:(?:thùng|chai|bình|lốc|hộp)\\s*)?([^,;\\n"
                        + "]{2,80}?)(?=\\s+(?:giao|địa chỉ|người nhận|phường|khu"
                        + " vực)\\b|\\s+và\\s+\\d{1,4}|[,;\\n"
                        + "]|$)");
    private static final Pattern PHONE = Pattern.compile("(?<!\\d)(?:\\+84|0)\\d{9,10}(?!\\d)");

    public ParsedMessage parse(String message) {
        if (message == null || message.isBlank() || message.length() > 2000)
            throw new IllegalArgumentException("Message must contain 1 to 2000 characters");
        List<RequestedItem> items = new ArrayList<>();
        Matcher matcher = ITEM.matcher(message);
        while (matcher.find()) {
            int qty = Integer.parseInt(matcher.group(1));
            String text =
                    matcher.group(2)
                            .trim()
                            .replaceAll("(?iu)\\b(giao|đến|tới|ở|tại)\\b.*$", "")
                            .trim();
            if (qty > 0 && !text.isBlank()) items.add(new RequestedItem(text, qty));
        }
        Matcher phoneMatcher = PHONE.matcher(message);
        String phone = phoneMatcher.find() ? phoneMatcher.group() : null;
        String address =
                extract(message, "(?iu)(?:địa chỉ|giao đến|giao tới)\\s*[:：]?\\s*([^,;\\n]+)");
        String name =
                extract(message, "(?iu)(?:tên người nhận|người nhận)\\s*[:：]?\\s*([^,;\\n]+)");
        String area = extract(message, "(?iu)(?:phường|xã|khu vực)\\s*[:：]?\\s*([^,;\\n]+)");
        Matcher iso = Pattern.compile("\\b(20\\d{2}-\\d{2}-\\d{2})\\b").matcher(message);
        OffsetDateTime at =
                iso.find()
                        ? LocalDate.parse(iso.group(1))
                                .atStartOfDay()
                                .atOffset(MessageOrderService.SHOP_OFFSET)
                        : null;
        Matcher hours =
                Pattern.compile(
                                "(?iu)\\b(\\d{1,2}):(\\d{2})(?:\\s*(?:-|đến|tới)\\s*(\\d{1,2}):(\\d{2}))?\\b")
                        .matcher(message);
        LocalTime start = null, end = null;
        if (hours.find()) {
            start =
                    LocalTime.of(
                            Integer.parseInt(hours.group(1)), Integer.parseInt(hours.group(2)));
            if (hours.group(3) != null)
                end =
                        LocalTime.of(
                                Integer.parseInt(hours.group(3)), Integer.parseInt(hours.group(4)));
        }
        return new ParsedMessage(items, name, phone, address, area, at, null, null, start, end);
    }

    private String extract(String input, String regex) {
        Matcher m = Pattern.compile(regex).matcher(input);
        return m.find() ? m.group(1).trim() : null;
    }
}
