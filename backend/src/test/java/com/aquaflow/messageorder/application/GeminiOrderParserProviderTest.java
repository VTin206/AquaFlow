package com.aquaflow.messageorder.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.jsonPath;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withServerError;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import com.fasterxml.jackson.databind.ObjectMapper;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;

class GeminiOrderParserProviderTest {
    private static final String URL =
            "https://gemini.test/v1beta/models/gemini-3.5-flash-lite:generateContent";
    private final ObjectMapper mapper = new ObjectMapper();
    private MockRestServiceServer server;
    private GeminiOrderParserProvider parser;

    @BeforeEach
    void setUp() {
        RestClient.Builder builder = RestClient.builder().baseUrl("https://gemini.test/v1beta");
        server = MockRestServiceServer.bindTo(builder).build();
        Clock clock = Clock.fixed(Instant.parse("2026-12-05T03:00:00Z"), ZoneOffset.UTC);
        parser =
                new GeminiOrderParserProvider(
                        builder.build(), mapper, "test-key", "gemini-3.5-flash-lite", clock);
    }

    @Test
    void parsesFullOrderAndSendsKeyDateAndJsonSchema() throws Exception {
        server.expect(requestTo(URL))
                .andExpect(method(HttpMethod.POST))
                .andExpect(header("x-goog-api-key", "test-key"))
                .andExpect(jsonPath("$.generationConfig.responseMimeType").value("application/json"))
                .andExpect(
                        jsonPath("$.systemInstruction.parts[0].text")
                                .value(org.hamcrest.Matchers.containsString("2026-12-05")))
                .andRespond(
                        gemini(
                                Map.of(
                                        "items",
                                        new Object[] {
                                            Map.of("product", "Aquafina 500ml", "quantity", 2)
                                        },
                                        "recipientName", "Lan",
                                        "recipientPhone", "0901 234 567",
                                        "deliveryAddress", "12 Lê Lợi",
                                        "deliveryArea", "Bến Thành",
                                        "deliveryDate", "2026-12-20",
                                        "startTime", "09:00",
                                        "endTime", "11:00")));

        var parsed = parser.parse("Đặt 2 Aquafina 500ml, người nhận: Lan, 0901234567 ...");

        assertThat(parsed.items())
                .containsExactly(new OrderMessageParser.RequestedItem("Aquafina 500ml", 2));
        assertThat(parsed.recipientName()).isEqualTo("Lan");
        assertThat(parsed.recipientPhone()).isEqualTo("0901234567");
        assertThat(parsed.deliveryAddress()).isEqualTo("12 Lê Lợi");
        assertThat(parsed.deliveryArea()).isEqualTo("Bến Thành");
        assertThat(parsed.requestedAt())
                .isEqualTo(OffsetDateTime.parse("2026-12-20T00:00:00+07:00"));
        assertThat(parsed.startTime()).isEqualTo(LocalTime.of(9, 0));
        assertThat(parsed.endTime()).isEqualTo(LocalTime.of(11, 0));
        server.verify();
    }

    @Test
    void missingDeliveryTimeLeavesTimeFieldsNullForServiceToAsk() throws Exception {
        server.expect(requestTo(URL))
                .andRespond(
                        gemini(
                                Map.of(
                                        "items",
                                        new Object[] {Map.of("product", "Lavie 19L", "quantity", 3)},
                                        "deliveryAddress", "12 Lê Lợi")));

        var parsed = parser.parse("Cho 3 bình Lavie 19L tới 12 Lê Lợi");

        assertThat(parsed.items()).hasSize(1);
        assertThat(parsed.requestedAt()).isNull();
        assertThat(parsed.requestedUntil()).isNull();
        assertThat(parsed.startTime()).isNull();
        assertThat(parsed.endTime()).isNull();
    }

    @Test
    void ambiguousProductIsPassedThroughForCatalogMatching() throws Exception {
        server.expect(requestTo(URL))
                .andRespond(
                        gemini(
                                Map.of(
                                        "items",
                                        new Object[] {Map.of("product", "nước", "quantity", 2)})));

        var parsed = parser.parse("Cho 2 thùng nước");

        assertThat(parsed.items())
                .containsExactly(new OrderMessageParser.RequestedItem("nước", 2));
    }

    @Test
    void invalidFieldsAreReportedWhileValidItemsAreRetained() throws Exception {
        server.expect(requestTo(URL))
                .andRespond(
                        gemini(
                                Map.of(
                                        "items",
                                        new Object[] {
                                            Map.of("product", "Aquafina 500ml", "quantity", -1),
                                            Map.of("product", " ", "quantity", 2),
                                            Map.of("product", "Lavie", "quantity", 5000),
                                            Map.of("product", "Dasani", "quantity", "abc"),
                                            Map.of("product", "Lavie 19L", "quantity", 1)
                                        },
                                        "recipientPhone", "12345",
                                        "deliveryDate", "20/12/2026",
                                        "startTime", "25:00",
                                        "endTime", "11:00",
                                        "recipientName", "null")));

        var parsed = parser.parse("tin nhắn lộn xộn");

        assertThat(parsed.items())
                .containsExactly(new OrderMessageParser.RequestedItem("Lavie 19L", 1));
        assertThat(parsed.recipientPhone()).isNull();
        assertThat(parsed.recipientName()).isNull();
        assertThat(parsed.requestedAt()).isNull();
        assertThat(parsed.startTime()).isNull();
        assertThat(parsed.endTime()).isEqualTo(LocalTime.of(11, 0));
        assertThat(parsed.invalidPhone()).isTrue();
        assertThat(parsed.invalidTime()).isTrue();
        assertThat(parsed.itemQuestions()).hasSize(4);
    }

    @Test
    void endTimeBeforeStartIsReported() throws Exception {
        server.expect(requestTo(URL))
                .andRespond(
                        gemini(Map.of("items", new Object[0], "startTime", "14:00", "endTime", "9:00")));

        var parsed = parser.parse("giao 14:00 - 9:00");

        assertThat(parsed.startTime()).isEqualTo(LocalTime.of(14, 0));
        assertThat(parsed.endTime()).isEqualTo(LocalTime.of(9, 0));
        assertThat(parsed.invalidTime()).isTrue();
    }

    @Test
    void exposesAddRemoveAndStairFloor() throws Exception {
        server.expect(requestTo(URL)).andRespond(gemini(Map.of(
                "items", new Object[]{
                        Map.of("product", "Aquafina", "quantity", 3, "action", "ADD"),
                        Map.of("product", "LaVie", "quantity", 0, "action", "REMOVE")},
                "stairFloor", 3)));
        var parsed = parser.parse("Thêm 3 Aquafina, bỏ LaVie, lên tầng 3 bằng thang bộ");
        assertThat(parsed.items()).containsExactly(
                new OrderMessageParser.RequestedItem("Aquafina", 3, OrderMessageParser.ItemAction.ADD),
                new OrderMessageParser.RequestedItem("LaVie", 0, OrderMessageParser.ItemAction.REMOVE));
        assertThat(parsed.stairFloor()).isEqualTo(3);
    }

    @Test
    void sendsCatalogAsInstructionAndConversationWithTheMessage() throws Exception {
        String system = "$.systemInstruction.parts[0].text";
        String user = "$.contents[0].parts[0].text";
        server.expect(requestTo(URL))
                .andExpect(jsonPath(system).value(org.hamcrest.Matchers.containsString("4 | Aquafina 500ml | Thùng")))
                .andExpect(jsonPath(system).value(org.hamcrest.Matchers.not(
                        org.hamcrest.Matchers.containsString("Bạn chọn loại nào?"))))
                .andExpect(jsonPath(user).value(org.hamcrest.Matchers.containsString("- id 3, số lượng 1")))
                .andExpect(jsonPath(user).value(org.hamcrest.Matchers.containsString("“aquafina” (số lượng 2)")))
                .andExpect(jsonPath(user).value(org.hamcrest.Matchers.containsString("Bạn chọn loại nào?")))
                .andExpect(jsonPath("$.contents[0].parts[1].text")
                        .value(org.hamcrest.Matchers.endsWith("loại 500ml nha")))
                .andRespond(gemini(Map.of("items", new Object[] {
                    Map.of("product", "Aquafina 500ml", "quantity", 2, "action", "SET", "productIds", List.of(4))})));

        var parsed = parser.parse("loại 500ml nha", CONTEXT);

        assertThat(parsed.items()).containsExactly(new OrderMessageParser.RequestedItem(
                "Aquafina 500ml", 2, OrderMessageParser.ItemAction.SET, List.of(4L)));
        server.verify();
    }

    @Test
    void requiresEveryFieldSoContactDetailsAreNotSkipped() throws Exception {
        server.expect(requestTo(URL))
                .andExpect(jsonPath("$.generationConfig.responseSchema.required")
                        .value(org.hamcrest.Matchers.containsInAnyOrder(
                                "items", "recipientName", "recipientPhone", "deliveryAddress", "deliveryArea",
                                "deliveryDate", "startTime", "endTime", "note", "replaceItems", "stairFloor",
                                "topics", "askedProductIds")))
                .andExpect(jsonPath("$.contents[0].parts[0].text").value("xin chào"))
                .andRespond(gemini(Map.of("items", new Object[0])));

        parser.parse("xin chào");

        server.verify();
    }

    @Test
    void ignoresProductIdsThatAreNotInTheCatalog() throws Exception {
        server.expect(requestTo(URL)).andRespond(gemini(Map.of("items", new Object[] {
            Map.of("product", "aquafina", "quantity", 2, "productIds", List.of(4, 999, "x", 4))})));

        assertThat(parser.parse("2 aquafina", CONTEXT).items()).singleElement()
                .extracting(OrderMessageParser.RequestedItem::productIds).isEqualTo(List.of(4L));
    }

    @Test
    void quantityQuestionNamesTheCatalogProduct() throws Exception {
        server.expect(requestTo(URL)).andRespond(gemini(Map.of("items", new Object[] {
            Map.of("product", "aqua nhỏ", "quantity", 0, "productIds", List.of(4))})));

        assertThat(parser.parse("vài thùng aqua nhỏ", CONTEXT).itemQuestions())
                .singleElement().asString().contains("“Aquafina 500ml”");
    }

    @Test
    void askingAPriceIsAQuestionAndNotAnOrderWithoutQuantity() throws Exception {
        server.expect(requestTo(URL)).andRespond(gemini(Map.of(
                "items", new Object[] {Map.of("product", "Aquafina", "quantity", 0, "productIds", List.of(4))},
                "topics", List.of("PRODUCTS", "SOMETHING_NEW"),
                "askedProductIds", List.of(4, 999))));

        var parsed = parser.parse("aquafina giá bao nhiêu", CONTEXT);

        assertThat(parsed.items()).isEmpty();
        assertThat(parsed.itemQuestions()).isEmpty();
        assertThat(parsed.topics()).containsExactly(OrderMessageParser.Topic.PRODUCTS);
        assertThat(parsed.askedProductIds()).containsExactly(4L);
    }

    private static final OrderMessageParser.ParseContext CONTEXT = new OrderMessageParser.ParseContext(
            List.of(new OrderMessageParser.CatalogProduct(3, "LaVie 500ml", "Thùng"),
                    new OrderMessageParser.CatalogProduct(4, "Aquafina 500ml", "Thùng")),
            List.of(new OrderMessageParser.DraftLine(3, 1)),
            List.of("Có nhiều sản phẩm phù hợp với “aquafina” (số lượng 2): Aquafina 500ml."),
            "Bạn chọn loại nào?");

    @Test
    void rejectsAnOversizedItemListWithoutSilentlyTruncating() throws Exception {
        var items = java.util.stream.IntStream.range(0, 21)
                .mapToObj(index -> Map.of("product", "Water " + index, "quantity", 1)).toList();
        server.expect(requestTo(URL)).andRespond(gemini(Map.of("items", items)));
        var parsed = parser.parse("Đặt 21 sản phẩm");
        assertThat(parsed.items()).isEmpty();
        assertThat(parsed.itemQuestions()).singleElement().asString().contains("20");
    }

    @Test
    void malformedGeminiContentThrows() {
        server.expect(requestTo(URL))
                .andRespond(
                        withSuccess(
                                "{\"candidates\":[{\"content\":{\"parts\":[{\"text\":\"không phải JSON\"}]}}]}",
                                MediaType.APPLICATION_JSON));

        assertThatThrownBy(() -> parser.parse("Đặt 2 Aquafina"))
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    void emptyCandidatesThrows() {
        server.expect(requestTo(URL))
                .andRespond(withSuccess("{\"candidates\":[]}", MediaType.APPLICATION_JSON));

        assertThatThrownBy(() -> parser.parse("Đặt 2 Aquafina"))
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    void httpErrorsPropagateSoServiceRepliesWithParserError() {
        server.expect(requestTo(URL)).andRespond(withServerError());
        assertThatThrownBy(() -> parser.parse("Đặt 2 Aquafina"))
                .isInstanceOf(RestClientException.class);
        server.verify();

        server.reset();
        server.expect(requestTo(URL)).andRespond(withStatus(HttpStatus.TOO_MANY_REQUESTS));
        server.expect(requestTo(URL)).andRespond(withStatus(HttpStatus.TOO_MANY_REQUESTS));
        assertThatThrownBy(() -> parser.parse("Đặt 2 Aquafina"))
                .isInstanceOf(RestClientException.class);
        server.verify();
    }

    @Test
    void retriesOnceWhenGeminiIsOverloaded() throws Exception {
        server.expect(requestTo(URL)).andRespond(withStatus(HttpStatus.SERVICE_UNAVAILABLE));
        server.expect(requestTo(URL))
                .andRespond(
                        gemini(
                                Map.of(
                                        "items",
                                        new Object[] {Map.of("product", "Lavie 19L", "quantity", 1)})));

        var parsed = parser.parse("1 Lavie 19L");

        assertThat(parsed.items()).hasSize(1);
        server.verify();
    }

    @Test
    void rejectsBlankOrTooLongMessageWithoutCallingGemini() {
        assertThatThrownBy(() -> parser.parse(" ")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> parser.parse("a".repeat(2001)))
                .isInstanceOf(IllegalArgumentException.class);
        server.verify();
    }

    @Test
    void requiresApiKey() {
        assertThatThrownBy(
                        () ->
                                new GeminiOrderParserProvider(
                                        RestClient.create(), mapper, " ", "m", Clock.systemUTC()))
                .isInstanceOf(IllegalArgumentException.class);
    }

    private org.springframework.test.web.client.ResponseCreator gemini(Map<String, Object> result)
            throws Exception {
        String inner = mapper.writeValueAsString(result);
        String body =
                mapper.writeValueAsString(
                        Map.of(
                                "candidates",
                                new Object[] {
                                    Map.of(
                                            "content",
                                            Map.of("parts", new Object[] {Map.of("text", inner)}))
                                }));
        return withSuccess(body, MediaType.APPLICATION_JSON);
    }
}
