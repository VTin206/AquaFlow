package com.aquaflow.messageorder.application;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import org.springframework.http.MediaType;
import org.springframework.web.client.HttpStatusCodeException;
import org.springframework.web.client.RestClient;

import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * Gọi Gemini để trích xuất sản phẩm, số lượng và thông tin giao hàng từ tin nhắn tiếng Việt.
 *
 * <p>Gemini chỉ trích xuất. Việc đối chiếu danh mục, hỏi lại khi thiếu và tạo đơn vẫn do {@link
 * MessageOrderService} làm. Trường nào Gemini trả sai định dạng thì bỏ (null) thay vì làm hỏng cả
 * tin, để service hỏi lại khách đúng phần còn thiếu.
 */
public class GeminiOrderParserProvider implements OrderMessageParser {
    static final String DEFAULT_BASE_URL = "https://generativelanguage.googleapis.com/v1beta";

    private static final Pattern PHONE = Pattern.compile("^(?:\\+84|0)\\d{9,10}$");
    private static final int MAX_ITEMS = 20;

    private static final String INSTRUCTION =
            """
            Bạn là bộ trích xuất đơn đặt nước uống của cửa hàng AquaFlow.
            Đọc tin nhắn tiếng Việt của khách và trả về JSON đúng schema. Quy tắc:
            - Chỉ trích xuất thông tin có trong tin nhắn. Không tự bịa. Không có thì để null; items để [] nếu không có sản phẩm.
            - items: mỗi sản phẩm một phần tử. product giữ nguyên tên khách viết (ví dụ "Aquafina 500ml"),
              bỏ đơn vị đóng gói như thùng/chai/bình/lốc. quantity là số nguyên dương.
              Viết dung tích dạng ngắn liền số: "19 lít"/"19 lit" thành "19L", "1,5 lít" thành "1.5L",
              "500 ml"/"500 mi-li" thành "500ml" (ví dụ "lavie 19 lít" là "lavie 19L").
              Nếu khách không nói số lượng thì không đưa sản phẩm đó vào.
              Giữ đúng số lượng khách viết, không tự sửa: số âm (ví dụ "-5") ghi đúng số âm; số lẻ hoặc phân số
              ("nửa bình", "1,5 chai") hay số quá lớn ("1 triệu thùng") thì không đưa sản phẩm đó vào.
              Tên chung chung như "nước", "nước suối", "bình nước" vẫn là sản phẩm: giữ nguyên trong items
              (ví dụ "cho 2 thùng nước" là product "nước", quantity 2); cửa hàng sẽ hỏi lại khách loại cụ thể.
            - recipientPhone: chỉ chữ số, có thể có tiền tố +84.
            - deliveryArea: tên phường/xã/khu vực, bỏ chữ "phường"/"xã".
            - deliveryDate: dạng yyyy-MM-dd. Hiểu "hôm nay", "mai", "thứ 7"... theo ngày hiện tại được cho.
            - startTime, endTime: dạng HH:mm (24 giờ). "9h-11h" là 09:00 và 11:00; "2h chiều" là 14:00.
            - note: ghi chú giao hàng khác (ví dụ "gọi trước khi tới"), nếu có.
            """;

    private static final Map<String, Object> RESPONSE_SCHEMA =
            Map.of(
                    "type", "OBJECT",
                    "properties",
                            Map.of(
                                    "items",
                                    Map.of(
                                            "type",
                                            "ARRAY",
                                            "items",
                                            Map.of(
                                                    "type", "OBJECT",
                                                    "properties",
                                                            Map.of(
                                                                    "product",
                                                                    Map.of("type", "STRING"),
                                                                    "quantity",
                                                                    Map.of("type", "INTEGER")),
                                                    "required", List.of("product", "quantity"))),
                                    "recipientName", nullableString(),
                                    "recipientPhone", nullableString(),
                                    "deliveryAddress", nullableString(),
                                    "deliveryArea", nullableString(),
                                    "deliveryDate", nullableString(),
                                    "startTime", nullableString(),
                                    "endTime", nullableString(),
                                    "note", nullableString()),
                    "required", List.of("items"));

    private final RestClient client;
    private final ObjectMapper mapper;
    private final String apiKey;
    private final String model;
    private final Clock clock;

    public GeminiOrderParserProvider(
            RestClient client, ObjectMapper mapper, String apiKey, String model, Clock clock) {
        if (apiKey == null || apiKey.isBlank())
            throw new IllegalArgumentException("GEMINI_API_KEY is required for the Gemini parser");
        this.client = client;
        this.mapper = mapper;
        this.apiKey = apiKey;
        this.model = model;
        this.clock = clock;
    }

    @Override
    public ParsedMessage parse(String message) {
        if (message == null || message.isBlank() || message.length() > 2000)
            throw new IllegalArgumentException("Message must contain 1 to 2000 characters");
        Map<String, Object> request = request(message);
        String body;
        try {
            body = call(request);
        } catch (HttpStatusCodeException e) {
            // Gemini quá tải (503) hoặc chạm giới hạn (429) thường chỉ thoáng qua: thử lại một lần.
            int status = e.getStatusCode().value();
            if (status != 503 && status != 429) throw e;
            body = call(request);
        }
        return toParsedMessage(extractJson(body));
    }

    private String call(Map<String, Object> request) {
        return client.post()
                .uri("/models/{model}:generateContent", model)
                .header("x-goog-api-key", apiKey)
                .contentType(MediaType.APPLICATION_JSON)
                .body(request)
                .retrieve()
                .body(String.class);
    }

    private Map<String, Object> request(String message) {
        LocalDate today = LocalDate.now(clock.withZone(MessageOrderService.SHOP_OFFSET));
        String instruction =
                INSTRUCTION
                        + "Ngày hiện tại: "
                        + today
                        + " ("
                        + today.getDayOfWeek()
                        + "), múi giờ +07:00.";
        return Map.of(
                "systemInstruction", Map.of("parts", List.of(Map.of("text", instruction))),
                "contents",
                        List.of(Map.of("role", "user", "parts", List.of(Map.of("text", message)))),
                "generationConfig",
                        Map.of(
                                "temperature", 0,
                                "responseMimeType", "application/json",
                                "responseSchema", RESPONSE_SCHEMA));
    }

    private JsonNode extractJson(String body) {
        try {
            JsonNode root = mapper.readTree(body);
            JsonNode text = root.path("candidates").path(0).path("content").path("parts").path(0)
                    .path("text");
            if (!text.isTextual()) throw new IllegalStateException("Gemini returned no content");
            JsonNode result = mapper.readTree(text.asText());
            if (!result.isObject()) throw new IllegalStateException("Gemini returned non-object");
            return result;
        } catch (com.fasterxml.jackson.core.JsonProcessingException e) {
            throw new IllegalStateException("Gemini returned invalid JSON", e);
        }
    }

    private ParsedMessage toParsedMessage(JsonNode json) {
        List<RequestedItem> items = new ArrayList<>();
        for (JsonNode item : json.path("items")) {
            String product = text(item, "product", 100);
            JsonNode qty = item.path("quantity");
            if (product == null || !qty.canConvertToInt()) continue;
            int quantity = qty.asInt();
            if (quantity <= 0 || quantity > 1000) continue;
            items.add(new RequestedItem(product, quantity));
            if (items.size() == MAX_ITEMS) break;
        }

        String phone = text(json, "recipientPhone", 20);
        if (phone != null) {
            phone = phone.replaceAll("[\\s.\\-()]", "");
            if (!PHONE.matcher(phone).matches()) phone = null;
        }

        LocalDate date = date(text(json, "deliveryDate", 10));
        LocalTime start = time(text(json, "startTime", 5));
        LocalTime end = time(text(json, "endTime", 5));
        if (start == null || (end != null && !end.isAfter(start))) end = null;
        OffsetDateTime at =
                date == null ? null : date.atStartOfDay().atOffset(MessageOrderService.SHOP_OFFSET);

        return new ParsedMessage(
                List.copyOf(items),
                text(json, "recipientName", 150),
                phone,
                text(json, "deliveryAddress", 1000),
                text(json, "deliveryArea", 150),
                at,
                null,
                text(json, "note", 500),
                start,
                end);
    }

    private static String text(JsonNode node, String field, int max) {
        JsonNode value = node.path(field);
        if (!value.isTextual()) return null;
        String s = value.asText().replace("\u0000", "").trim();
        if (s.isEmpty() || s.equalsIgnoreCase("null")) return null;
        return s.length() > max ? null : s;
    }

    private static LocalDate date(String value) {
        if (value == null) return null;
        try {
            return LocalDate.parse(value);
        } catch (DateTimeParseException e) {
            return null;
        }
    }

    private static LocalTime time(String value) {
        if (value == null) return null;
        try {
            return LocalTime.parse(value.length() == 4 ? "0" + value : value);
        } catch (DateTimeParseException e) {
            return null;
        }
    }

    private static Map<String, Object> nullableString() {
        return Map.of("type", "STRING", "nullable", true);
    }
}
