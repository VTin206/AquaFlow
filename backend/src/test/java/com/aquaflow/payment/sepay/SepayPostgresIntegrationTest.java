package com.aquaflow.payment.sepay;

import com.aquaflow.payment.PaymentService;
import com.aquaflow.payment.sepay.SepayDtos.Webhook;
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

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicLong;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = {"app.jwt.secret=test-test-test-test-test-test-test-test", "app.sepay.webhook-api-key=test-sepay-key"})
@AutoConfigureMockMvc
@EnabledIfEnvironmentVariable(named = "DB_URL", matches = ".+")
class SepayPostgresIntegrationTest {
    private static final String ACCOUNT = "0123456789";
    private static final AtomicLong SEPAY_IDS = new AtomicLong(System.nanoTime());

    @Autowired SepayService service;
    @Autowired PaymentService payments;
    @Autowired JdbcTemplate jdbc;
    @Autowired MockMvc mvc;
    long order;
    String previousSettings;

    @BeforeEach
    void setup() {
        jdbc.update("INSERT INTO roles(code,name) VALUES ('ADMIN','Administrator') ON CONFLICT (code) DO NOTHING");
        long actor = jdbc.queryForObject("INSERT INTO users(role_id,full_name,email,password_hash) VALUES ((SELECT id FROM roles WHERE code='ADMIN'),'Sepay staff',?,'unused') RETURNING id",
                Long.class, UUID.randomUUID() + "@sepay.test");
        long customer = jdbc.queryForObject("INSERT INTO customers(full_name) VALUES ('Sepay customer') RETURNING id", Long.class);
        order = jdbc.queryForObject("INSERT INTO orders(order_code,customer_id,created_by,channel,fulfillment_type,status,subtotal) VALUES (?,?,?,'MESSAGE','DELIVERY','CONFIRMED',100000) RETURNING id",
                Long.class, UUID.randomUUID().toString().substring(0, 20), customer, actor);
        previousSettings = jdbc.queryForObject("SELECT settings::text FROM store_settings WHERE id=1", String.class);
        jdbc.update("UPDATE store_settings SET settings = settings || jsonb_build_object('bankName','MB Bank','bankAccount',?,'bankHolder','AQUAFLOW') WHERE id=1", ACCOUNT);
    }

    @AfterEach
    void restoreSettings() {
        jdbc.update("UPDATE store_settings SET settings=?::jsonb WHERE id=1", previousSettings);
    }

    Webhook incoming(String content, String amount) {
        return new Webhook(SEPAY_IDS.incrementAndGet(), "MBBank", "2026-12-04 10:00:00", ACCOUNT, null, content, "in",
                new BigDecimal(amount), "FT" + SEPAY_IDS.get(), null);
    }

    String paymentStatus() {
        return jdbc.queryForObject("SELECT payment_status FROM orders WHERE id=?", String.class, order);
    }

    @Test
    void exactTransferIsRecordedOnceAndReplaysAreIgnored() {
        var request = service.paymentRequest(order);
        assertThat(request.status()).isEqualTo("PENDING");
        assertThat(request.amount()).isEqualByComparingTo("100000");
        assertThat(service.paymentRequest(order).paymentCode()).isEqualTo(request.paymentCode());

        var webhook = incoming("NGUYEN VAN A " + request.paymentCode().toLowerCase() + " chuyen tien", "100000");
        assertThat(service.receive(webhook)).isEqualTo("MATCHED");
        assertThat(service.receive(webhook)).isEqualTo("DUPLICATE");

        assertThat(paymentStatus()).isEqualTo("PAID");
        var receipts = payments.payments(order).payments();
        assertThat(receipts).hasSize(1);
        assertThat(receipts.get(0).method()).isEqualTo("BANK_TRANSFER");
        assertThat(receipts.get(0).recordedByName()).isEqualTo("SePay (tự động)");
        assertThat(service.paymentRequest(order).status()).isEqualTo("PAID");
    }

    @Test
    void mismatchedTransfersWaitForManualReview() {
        String code = service.paymentRequest(order).paymentCode();
        assertThat(service.receive(incoming("chuyen tien khong ghi ma", "100000"))).isEqualTo("UNMATCHED");
        assertThat(service.receive(incoming(code, "99000"))).isEqualTo("UNDERPAID");
        assertThat(service.receive(incoming(code, "100001"))).isEqualTo("OVERPAID");
        var wrongAccount = incoming(code, "100000");
        assertThat(service.receive(new Webhook(wrongAccount.id(), "MBBank", null, "999999999", null, code, "in",
                new BigDecimal("100000"), null, null))).isEqualTo("WRONG_ACCOUNT");
        assertThat(service.receive(new Webhook(SEPAY_IDS.incrementAndGet(), "MBBank", null, ACCOUNT, null, code, "out",
                new BigDecimal("100000"), null, null))).isEqualTo("OUTGOING");

        assertThat(paymentStatus()).isEqualTo("UNPAID");
        assertThat(payments.payments(order).payments()).isEmpty();
        assertThat(service.transactions("UNDERPAID")).anyMatch(t -> t.orderId() != null && t.orderId() == order);
    }

    @Test
    void cancelledOrderIsNotPaidAutomatically() {
        String code = service.paymentRequest(order).paymentCode();
        jdbc.update("UPDATE orders SET status='CANCELLED' WHERE id=?", order);
        assertThat(service.receive(incoming(code, "100000"))).isEqualTo("ORDER_CLOSED");
        assertThat(payments.payments(order).payments()).isEmpty();
        assertThat(service.paymentRequest(order).status()).isEqualTo("UNAVAILABLE");
    }

    @Test
    void requestFollowsRemainingDueAfterPartialCashPayment() {
        String code = service.paymentRequest(order).paymentCode();
        jdbc.update("""
                WITH p AS (INSERT INTO payments(order_id,direction,method,amount,status,recorded_by,confirmed_at)
                  VALUES (?,'IN','CASH',40000,'CONFIRMED',(SELECT created_by FROM orders WHERE id=?),NOW()) RETURNING id)
                INSERT INTO payment_allocations(payment_id,allocation_type,amount) SELECT id,'SALE',40000 FROM p
                """, order, order);
        var request = service.paymentRequest(order);
        assertThat(request.paymentCode()).isEqualTo(code);
        assertThat(request.amount()).isEqualByComparingTo("60000");
        assertThat(service.receive(incoming(code, "60000"))).isEqualTo("MATCHED");
    }

    @Test
    void concurrentDeliveriesOfTheSameTransactionRecordOnePayment() throws Exception {
        String code = service.paymentRequest(order).paymentCode();
        var webhook = incoming(code, "100000");
        var barrier = new CyclicBarrier(2);
        try (var pool = Executors.newFixedThreadPool(2)) {
            Callable<String> action = () -> { barrier.await(); return service.receive(webhook); };
            var a = pool.submit(action);
            var b = pool.submit(action);
            assertThat(List.of(a.get(10, TimeUnit.SECONDS), b.get(10, TimeUnit.SECONDS))).containsExactlyInAnyOrder("MATCHED", "DUPLICATE");
        }
        assertThat(payments.payments(order).payments()).hasSize(1);
    }

    @Test
    void guestGetsThePaymentCodeWithTheTrackingToken() throws Exception {
        String token = "trk-" + UUID.randomUUID();
        jdbc.update("UPDATE orders SET tracking_token=? WHERE id=?", token, order);
        String code = service.paymentRequest(order).paymentCode();
        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get("/api/v1/order-tracking/" + token + "/payment-request"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("PENDING"))
                .andExpect(jsonPath("$.paymentCode").value(code));
        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get("/api/v1/order-tracking/khong-co/payment-request"))
                .andExpect(status().isNotFound());
    }

    @Test
    void webhookRequiresTheApiKey() throws Exception {
        String body = "{\"id\":" + SEPAY_IDS.incrementAndGet() + ",\"accountNumber\":\"" + ACCOUNT
                + "\",\"content\":\"x\",\"transferType\":\"in\",\"transferAmount\":1000}";
        mvc.perform(post("/api/v1/payments/sepay/webhook").contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isUnauthorized());
        mvc.perform(post("/api/v1/payments/sepay/webhook").header("Authorization", "Apikey wrong")
                .contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().isUnauthorized());
        mvc.perform(post("/api/v1/payments/sepay/webhook").header("Authorization", "Apikey test-sepay-key")
                .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isOk()).andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.result").value("UNMATCHED"));
    }
}
