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

    private static final String INSTRUCTION =
            """
            Bạn là bộ trích xuất đơn đặt nước uống của cửa hàng AquaFlow.
            Đọc tin nhắn tiếng Việt của khách và trả về JSON đúng schema. Quy tắc:
            - Chỉ trích xuất thông tin có trong tin nhắn. Không tự bịa. Không có thì để null; items để [] nếu không có sản phẩm.
            - items: mỗi thao tác trên một sản phẩm là một phần tử. product giữ nguyên tên khách viết
              (ví dụ "Aquafina 500ml"), bỏ đơn vị đóng gói như thùng/chai/bình/lốc.
              action dùng SET (đặt hoặc đổi thành số lượng cụ thể), ADD (thêm số lượng vào nháp),
              SUBTRACT (bớt số lượng), REMOVE (bỏ hẳn sản phẩm; quantity = 0).
              Ví dụ "2 chai Aquafina và thêm 3 chai Aquafina" trả hai phần tử SET 2 và ADD 3.
              Với "thêm 3 Aquafina nữa" chỉ trả ADD 3, không đoán số lượng đã có.
              Với "bỏ Aquafina" trả REMOVE 0, không được biến thành SET.
              replaceItems = true chỉ khi khách yêu cầu thay toàn bộ danh sách hoặc "chỉ giữ/chỉ lấy" các sản phẩm;
              khi đó chỉ đưa các dòng cần giữ vào items với action SET.
              Viết dung tích dạng ngắn liền số: "19 lít"/"19 lit" thành "19L", "1,5 lít" thành "1.5L",
              "500 ml"/"500 mi-li" thành "500ml" (ví dụ "lavie 19 lít" là "lavie 19L").
              Nếu khách không nói số lượng hoặc nói số lẻ, phân số hay số quá lớn, ghi quantity = 0
              với action SET để cửa hàng hỏi lại; không tự làm tròn hoặc bỏ dòng.
              Giữ đúng số lượng khách viết, kể cả số âm. Không cắt bớt danh sách dù có nhiều hơn 20 dòng.
              Tên chung chung như "nước", "nước suối", "bình nước" vẫn là sản phẩm: giữ nguyên trong items
              (ví dụ "cho 2 thùng nước" là product "nước", quantity 2); cửa hàng sẽ hỏi lại khách loại cụ thể.
            - recipientPhone: chỉ chữ số, có thể có tiền tố +84. Nếu khách đưa số điện thoại sai
              (ví dụ "đổi số điện thoại thành 12345"), vẫn trả số họ nói, để cửa hàng hỏi lại.
            - deliveryArea: tên phường/xã hoặc khu vực giao hàng. Nhận cả địa danh viết tắt
              hoặc không dấu, ví dụ "bến thành hcm" là Bến Thành.
              Địa chỉ đường và số nhà để riêng; chỉ tên phường không phải địa chỉ đầy đủ.
            - deliveryDate: dạng yyyy-MM-dd. Hiểu "hôm nay", "mai", "thứ 7"... theo ngày hiện tại được cho.
              Nếu khách chỉ nói giờ mà không nói ngày, deliveryDate phải là null.
            - startTime, endTime: dạng HH:mm (24 giờ). "9h-11h" là 09:00 và 11:00; "2h chiều" là 14:00.
              Giữ nguyên cả hai mốc giờ khách yêu cầu, kể cả nếu giờ kết thúc trước giờ bắt đầu.
              Không tự sửa giờ hoặc bỏ giờ kết thúc; cửa hàng sẽ yêu cầu khách chỉnh lại.
            - stairFloor: số tầng đi thang bộ nếu khách nói rõ (ví dụ "lên tầng 3 bằng thang bộ" = 3).
              Nếu dùng thang máy hoặc ở tầng trệt, trả 0. Nếu chưa nói rõ, trả null.
            - note: ghi chú giao hàng khác (ví dụ "gọi trước khi tới"), nếu có.
            """;

    private static final Map<String, Object> RESPONSE_SCHEMA =
            Map.of(
                    "type", "OBJECT",
                    "properties",
                            Map.ofEntries(
                                    Map.entry("items", Map.of(
                                            "type", "ARRAY",
                                            "items", Map.of(
                                                    "type", "OBJECT",
                                                    "properties", Map.of(
                                                            "product", Map.of("type", "STRING"),
                                                            "quantity", Map.of("type", "INTEGER"),
                                                            "action", Map.of("type", "STRING", "enum",
                                                                    List.of("SET", "ADD", "REMOVE", "SUBTRACT"))),
                                                    "required", List.of("product", "quantity", "action")))),
                                    Map.entry("recipientName", nullableString()),
                                    Map.entry("recipientPhone", nullableString()),
                                    Map.entry("deliveryAddress", nullableString()),
                                    Map.entry("deliveryArea", nullableString()),
                                    Map.entry("deliveryDate", nullableString()),
                                    Map.entry("startTime", nullableString()),
                                    Map.entry("endTime", nullableString()),
                                    Map.entry("note", nullableString()),
                                    Map.entry("replaceItems", Map.of("type", "BOOLEAN")),
                                    Map.entry("stairFloor", Map.of("type", "INTEGER", "nullable", true))),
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
        List<String> questions = new ArrayList<>();
        JsonNode rawItems = json.path("items");
        if (!rawItems.isArray()) throw new IllegalStateException("Gemini returned invalid item list");
        if (rawItems.size() > MAX_ITEMS) {
            questions.add("Mỗi đơn nháp hỗ trợ tối đa " + MAX_ITEMS + " dòng sản phẩm. Vui lòng chia đơn.");
        } else {
            for (JsonNode item : rawItems) {
                String product = text(item, "product", 100);
                JsonNode quantity = item.path("quantity");
                ItemAction action = action(item);
                if (product == null || !quantity.isIntegralNumber() || !quantity.canConvertToInt()
                        || quantity.asInt() > 1000 || quantity.asInt() < 0
                        || (quantity.asInt() == 0 && action != ItemAction.REMOVE)
                        || (action == ItemAction.REMOVE && quantity.asInt() != 0)) {
                    questions.add("Vui lòng kiểm tra số lượng của "
                            + (product == null ? "sản phẩm chưa rõ" : "“" + product + "”")
                            + " (số nguyên từ 1 đến 1000).");
                    continue;
                }
                items.add(new RequestedItem(product, quantity.asInt(), action));
            }
        }

        String phone = text(json, "recipientPhone", 100);
        if (phone != null) phone = phone.replaceAll("[\\s.\\-()]", "");
        boolean invalidPhone = phone != null && !PHONE.matcher(phone).matches();
        if (invalidPhone) phone = null;

        String rawDate = text(json, "deliveryDate", 20);
        String rawStart = text(json, "startTime", 10);
        String rawEnd = text(json, "endTime", 10);
        LocalDate date = date(rawDate);
        LocalTime start = time(rawStart);
        LocalTime end = time(rawEnd);
        boolean invalidTime = (rawDate != null && date == null)
                || (rawStart != null && start == null)
                || (rawEnd != null && (end == null || start == null || !end.isAfter(start)));
        OffsetDateTime at = date == null ? null : date.atStartOfDay().atOffset(MessageOrderService.SHOP_OFFSET);

        JsonNode floor = json.path("stairFloor");
        Integer stairFloor = null;
        if (!floor.isMissingNode() && !floor.isNull()) {
            if (floor.isIntegralNumber() && floor.canConvertToInt() && floor.asInt() >= 0 && floor.asInt() <= 30) {
                stairFloor = floor.asInt();
            } else {
                questions.add("Số tầng đi thang bộ phải từ 0 đến 30.");
            }
        }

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
                end,
                json.path("replaceItems").asBoolean(false),
                stairFloor,
                invalidPhone,
                invalidTime,
                List.copyOf(questions));
    }

    private static ItemAction action(JsonNode item) {
        String action = item.path("action").asText("SET");
        try {
            return ItemAction.valueOf(action);
        } catch (IllegalArgumentException e) {
            throw new IllegalStateException("Gemini returned invalid item action", e);
        }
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
