package com.aquaflow.messageorder.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.aquaflow.auth.domain.UserStatus;
import com.aquaflow.auth.repository.UserRepository;
import com.aquaflow.auth.security.AuthUserDetails;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

import java.time.OffsetDateTime;
import java.time.format.DateTimeFormatter;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Nghiệm thu Website Chat (Task 2) qua HTTP với hai tài khoản khách: quyền truy cập nháp, sửa sản phẩm
 * và thông tin giao, hủy, xác nhận lặp, giữ kho đúng một lần và trạng thái thanh toán SePay. Bộ phân
 * tích dùng mock (không có GEMINI_API_KEY) và webhook SePay được gọi trực tiếp với API key thử.
 */
@EnabledIfEnvironmentVariable(named = "DB_URL", matches = ".+")
@SpringBootTest(
        properties = {
            "app.jwt.secret=test-test-test-test-test-test-test-test",
            "app.sepay.webhook-api-key=test-sepay-key"
        })
@AutoConfigureMockMvc
class WebsiteChatAcceptanceIntegrationTest {
    private static final String BASE = "/api/v1/message-orders";
    private static final String ACCOUNT = "0123456789";
    private static final AtomicLong SEPAY_IDS = new AtomicLong(System.nanoTime());

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @Autowired UserRepository users;
    @Autowired ObjectMapper json;

    private final String suffix = UUID.randomUUID().toString().substring(0, 8);
    private final String waterName = "ChatWater" + suffix;
    private final String sodaName = "ChatSoda" + suffix;
    private long water;
    private long soda;
    private long retired;
    private long waterBatch;
    private long sodaBatch;
    private RequestPostProcessor alice;
    private RequestPostProcessor bob;
    private long aliceCustomer;
    private String previousSettings;

    @BeforeEach
    void setup() {
        water = product(waterName, 10000, true);
        soda = product(sodaName, 15000, true);
        retired = product("ChatRetired" + suffix, 5000, false);
        waterBatch = batch(water, 20);
        sodaBatch = batch(soda, 20);
        long aliceUser = customerUser("Alice");
        aliceCustomer =
                jdbc.queryForObject(
                        "SELECT id FROM customers WHERE user_id = ?", Long.class, aliceUser);
        alice = principal(aliceUser);
        bob = principal(customerUser("Bob"));
        previousSettings =
                jdbc.queryForObject(
                        "SELECT settings::text FROM store_settings WHERE id = 1", String.class);
        jdbc.update(
                "UPDATE store_settings SET settings = settings || jsonb_build_object('bankName',"
                        + " 'MB Bank', 'bankAccount', ?, 'bankHolder', 'AQUAFLOW') WHERE id = 1",
                ACCOUNT);
    }

    @AfterEach
    void restoreSettings() {
        jdbc.update("UPDATE store_settings SET settings = ?::jsonb WHERE id = 1", previousSettings);
    }

    @Test
    void anotherCustomerCannotSeeOrChangeTheDraft() throws Exception {
        long draft = startDraft(alice, 2);

        call(get(BASE + "/drafts"), bob).andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(0));
        call(get(BASE + "/messages"), bob).andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(0));
        call(get(BASE + "/drafts/" + draft), bob).andExpect(status().isNotFound());
        call(put(BASE + "/drafts/" + draft).content(update(water, 5, "Phường Bến Thành")), bob)
                .andExpect(status().isNotFound());
        JsonNode own = read(call(get(BASE + "/drafts/" + draft), alice));
        call(post(BASE + "/drafts/" + draft + "/confirm").content(review(own)), bob)
                .andExpect(status().isNotFound());
        call(post(BASE + "/drafts/" + draft + "/cancel"), bob).andExpect(status().isNotFound());

        // Không đăng nhập hoặc tài khoản nhân viên không dùng được Website Chat.
        mvc.perform(get(BASE + "/drafts")).andExpect(status().isUnauthorized());
        mvc.perform(get(BASE + "/drafts").with(user("staff").roles("SALES_STAFF")))
                .andExpect(status().isForbidden());

        JsonNode unchanged = read(call(get(BASE + "/drafts/" + draft), alice));
        assertThat(unchanged.path("status").asText()).isEqualTo("NEEDS_INFO");
        assertThat(unchanged.path("items").get(0).path("quantity").asInt()).isEqualTo(2);
        assertThat(ordersOf(aliceCustomer)).isZero();
    }

    @Test
    void customerEditsProductsAndDeliveryDetailsAndInvalidEditsChangeNothing() throws Exception {
        long draft = startDraft(alice, 2);

        // Đổi sản phẩm: bỏ nước, lấy 3 soda và 1 nước; điền đủ thông tin giao thì nháp sẵn sàng.
        String body =
                """
                {"recipientName":"Lan","recipientPhone":"0901234567","deliveryAddress":"12 Lê Lợi",
                 "deliveryArea":"Phường Bến Thành","requestedDeliveryAt":"%s","requestedDeliveryUntil":"%s",
                 "note":"Gọi trước khi giao","items":[{"productId":%d,"quantity":3},{"productId":%d,"quantity":1}]}
                """
                        .formatted(from(), from().plusHours(2), soda, water);
        JsonNode edited = read(call(put(BASE + "/drafts/" + draft).content(body), alice));
        assertThat(edited.path("status").asText()).isEqualTo("READY");
        assertThat(edited.path("subtotal").decimalValue()).isEqualByComparingTo("55000");
        assertThat(edited.path("items")).hasSize(2);
        assertThat(edited.path("recipientName").asText()).isEqualTo("Lan");
        assertThat(edited.path("note").asText()).isEqualTo("Gọi trước khi giao");

        // Các lần sửa sai bị từ chối và không làm thay đổi bản nháp đã lưu.
        call(put(BASE + "/drafts/" + draft).content(update(water, 1, "Phường Không Tồn Tại")), alice)
                .andExpect(status().isBadRequest());
        call(put(BASE + "/drafts/" + draft).content(update(retired, 1, "Phường Bến Thành")), alice)
                .andExpect(status().isBadRequest());
        String duplicate =
                update(water, 1, "Phường Bến Thành")
                        .replace(
                                "\"items\":[{",
                                "\"items\":[{\"productId\":" + water + ",\"quantity\":2},{");
        call(put(BASE + "/drafts/" + draft).content(duplicate), alice)
                .andExpect(status().isBadRequest());
        String reversedWindow =
                body.replace(from().plusHours(2).toString(), from().minusHours(1).toString());
        call(put(BASE + "/drafts/" + draft).content(reversedWindow), alice)
                .andExpect(status().isBadRequest());

        JsonNode stored = read(call(get(BASE + "/drafts/" + draft), alice));
        assertThat(stored.path("updatedAt").asText()).isEqualTo(edited.path("updatedAt").asText());
        assertThat(stored.path("subtotal").decimalValue()).isEqualByComparingTo("55000");
        assertThat(reserved(waterBatch) + reserved(sodaBatch)).isZero();
    }

    @Test
    void cancelledDraftCannotBeEditedOrConfirmed() throws Exception {
        long draft = startDraft(alice, 2);
        JsonNode ready = read(call(put(BASE + "/drafts/" + draft).content(update(water, 2, "Phường Bến Thành")), alice));
        assertThat(ready.path("status").asText()).isEqualTo("READY");

        call(post(BASE + "/drafts/" + draft + "/cancel"), alice)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("CANCELLED"));
        call(post(BASE + "/drafts/" + draft + "/cancel"), alice).andExpect(status().isConflict());
        call(put(BASE + "/drafts/" + draft).content(update(water, 3, "Phường Bến Thành")), alice)
                .andExpect(status().isConflict());
        call(post(BASE + "/drafts/" + draft + "/confirm").content(review(ready)), alice)
                .andExpect(status().isConflict());

        assertThat(ordersOf(aliceCustomer)).isZero();
        assertThat(reserved(waterBatch)).isZero();
        // Tin nhắn mới sau khi hủy mở một bản nháp khác, không hồi sinh bản đã hủy.
        long next = startDraft(alice, 1);
        assertThat(next).isNotEqualTo(draft);
    }

    @Test
    void repeatedConfirmationCreatesOneOrderReservesStockOnceAndSepayMarksItPaid() throws Exception {
        long draft = startDraft(alice, 2);
        JsonNode ready = read(call(put(BASE + "/drafts/" + draft).content(update(water, 3, "Phường Bến Thành")), alice));

        // Bản tóm tắt cũ (trước lần sửa) không được dùng để xác nhận.
        String stale = "{\"updatedAt\":\"" + OffsetDateTime.now().minusDays(1) + "\",\"subtotal\":30000}";
        call(post(BASE + "/drafts/" + draft + "/confirm").content(stale), alice)
                .andExpect(status().isConflict());
        assertThat(ordersOf(aliceCustomer)).isZero();

        JsonNode first = read(call(post(BASE + "/drafts/" + draft + "/confirm").content(review(ready)), alice));
        JsonNode again = read(call(post(BASE + "/drafts/" + draft + "/confirm").content(review(ready)), alice));
        long order = first.path("order").path("id").asLong();
        assertThat(first.path("draft").path("status").asText()).isEqualTo("CONFIRMED");
        assertThat(first.path("order").path("channel").asText()).isEqualTo("MESSAGE");
        assertThat(first.path("order").path("status").asText()).isEqualTo("CONFIRMED");
        assertThat(again.path("order").path("id").asLong()).isEqualTo(order);
        assertThat(ordersOf(aliceCustomer)).isEqualTo(1);
        assertThat(reserved(waterBatch)).isEqualTo(3);

        // Nháp đã xác nhận thì đóng: không sửa, không hủy.
        call(put(BASE + "/drafts/" + draft).content(update(water, 5, "Phường Bến Thành")), alice)
                .andExpect(status().isConflict());
        call(post(BASE + "/drafts/" + draft + "/cancel"), alice).andExpect(status().isConflict());

        // Trang đơn của khách: chỉ chủ đơn thấy đơn và mã thanh toán.
        String payment = "/api/v1/customer/orders/" + order + "/payment-request";
        call(get("/api/v1/customer/orders/" + order), bob).andExpect(status().isNotFound());
        call(get(payment), bob).andExpect(status().isNotFound());
        JsonNode request = read(call(get(payment), alice));
        assertThat(request.path("status").asText()).isEqualTo("PENDING");
        assertThat(request.path("amount").decimalValue()).isEqualByComparingTo("30000");
        assertThat(request.path("bankAccount").asText()).isEqualTo(ACCOUNT);
        String code = request.path("paymentCode").asText();
        assertThat(code).matches("DH[A-Z0-9]{8}");
        assertThat(read(call(get(payment), alice)).path("paymentCode").asText()).isEqualTo(code);

        // SePay báo tiền vào đúng mã, đủ tiền: đơn chuyển PAID; webhook gửi lại không ghi thêm.
        String webhook = webhook("MOMO-" + code + "-CHUYEN TIEN", 30000);
        sepay(webhook).andExpect(status().isOk()).andExpect(jsonPath("$.result").value("MATCHED"));
        sepay(webhook).andExpect(status().isOk()).andExpect(jsonPath("$.result").value("DUPLICATE"));
        mvc.perform(
                        post("/api/v1/payments/sepay/webhook")
                                .header("Authorization", "Apikey wrong")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(webhook(code, 30000)))
                .andExpect(status().isUnauthorized());

        assertThat(read(call(get(payment), alice)).path("status").asText()).isEqualTo("PAID");
        assertThat(
                        jdbc.queryForObject(
                                "SELECT payment_status FROM orders WHERE id = ?", String.class, order))
                .isEqualTo("PAID");
        assertThat(
                        jdbc.queryForObject(
                                "SELECT count(*) FROM payments WHERE order_id = ? AND method ="
                                        + " 'BANK_TRANSFER'",
                                Long.class,
                                order))
                .isEqualTo(1);
        assertThat(ordersOf(aliceCustomer)).isEqualTo(1);
        assertThat(reserved(waterBatch)).isEqualTo(3);
    }

    private long startDraft(RequestPostProcessor who, int quantity) throws Exception {
        JsonNode reply =
                read(
                        call(
                                post(BASE + "/messages")
                                        .content(
                                                json.writeValueAsString(
                                                        java.util.Map.of(
                                                                "content",
                                                                "Đặt " + quantity + " " + waterName))),
                                who));
        assertThat(reply.size()).isGreaterThanOrEqualTo(2);
        JsonNode drafts = read(call(get(BASE + "/drafts"), who));
        JsonNode active = drafts.get(0);
        assertThat(active.path("status").asText()).isEqualTo("NEEDS_INFO");
        assertThat(active.path("items").get(0).path("productId").asLong()).isEqualTo(water);
        return active.path("id").asLong();
    }

    private String update(long productId, int quantity, String area) {
        return """
                {"recipientName":"Lan","recipientPhone":"0901234567","deliveryAddress":"12 Lê Lợi",
                 "deliveryArea":"%s","requestedDeliveryAt":"%s","requestedDeliveryUntil":"%s",
                 "note":null,"items":[{"productId":%d,"quantity":%d}]}
                """
                .formatted(area, from(), from().plusHours(2), productId, quantity);
    }

    private static OffsetDateTime from() {
        return OffsetDateTime.now(java.time.ZoneOffset.ofHours(7))
                .plusDays(1)
                .withHour(9)
                .withMinute(0)
                .withSecond(0)
                .withNano(0);
    }

    private String review(JsonNode draft) {
        return "{\"updatedAt\":\""
                + draft.path("updatedAt").asText()
                + "\",\"subtotal\":"
                + draft.path("subtotal").decimalValue()
                + "}";
    }

    private String webhook(String content, long amount) throws Exception {
        return json.writeValueAsString(
                java.util.Map.of(
                        "id", SEPAY_IDS.incrementAndGet(),
                        "gateway", "MBBank",
                        "transactionDate",
                                OffsetDateTime.now()
                                        .format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")),
                        "accountNumber", ACCOUNT,
                        "content", content,
                        "transferType", "in",
                        "transferAmount", amount,
                        "referenceCode", "FT" + SEPAY_IDS.get()));
    }

    private ResultActions sepay(String body) throws Exception {
        return mvc.perform(
                post("/api/v1/payments/sepay/webhook")
                        .header("Authorization", "Apikey test-sepay-key")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body));
    }

    private ResultActions call(MockHttpServletRequestBuilder request, RequestPostProcessor who)
            throws Exception {
        return mvc.perform(request.with(who).contentType(MediaType.APPLICATION_JSON));
    }

    private JsonNode read(ResultActions result) throws Exception {
        String body =
                result.andExpect(status().isOk())
                        .andReturn()
                        .getResponse()
                        .getContentAsString(java.nio.charset.StandardCharsets.UTF_8);
        return json.readTree(body);
    }

    private long product(String name, int price, boolean active) {
        return jdbc.queryForObject(
                "INSERT INTO products (sku, name, unit, sale_price, active) VALUES (?, ?, 'chai',"
                        + " ?, ?) RETURNING id",
                Long.class,
                name,
                name,
                price,
                active);
    }

    private long batch(long productId, int onHand) {
        long id =
                jdbc.queryForObject(
                        "INSERT INTO product_batches (product_id, lot_code, expires_on) VALUES (?,"
                                + " 'website-chat-test', current_date + 365) RETURNING id",
                        Long.class,
                        productId);
        jdbc.update("INSERT INTO inventory_balances (batch_id, on_hand) VALUES (?, ?)", id, onHand);
        return id;
    }

    private long customerUser(String name) {
        long user =
                jdbc.queryForObject(
                        "INSERT INTO users (role_id, full_name, email, password_hash) SELECT id, ?,"
                                + " ?, 'unused' FROM roles WHERE code = 'CUSTOMER' RETURNING id",
                        Long.class,
                        name,
                        UUID.randomUUID() + "@website-chat.test");
        jdbc.update("INSERT INTO customers (user_id, full_name) VALUES (?, ?)", user, name);
        return user;
    }

    private RequestPostProcessor principal(long userId) {
        return user(new AuthUserDetails(users.findByIdAndStatus(userId, UserStatus.ACTIVE).orElseThrow()));
    }

    private long ordersOf(long customerId) {
        return jdbc.queryForObject(
                "SELECT count(*) FROM orders WHERE customer_id = ?", Long.class, customerId);
    }

    private int reserved(long batchId) {
        return jdbc.queryForObject(
                "SELECT reserved FROM inventory_balances WHERE batch_id = ?", Integer.class, batchId);
    }
}
