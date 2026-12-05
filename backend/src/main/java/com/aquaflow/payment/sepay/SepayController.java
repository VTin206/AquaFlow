package com.aquaflow.payment.sepay;

import com.aquaflow.auth.security.AuthUserDetails;
import com.aquaflow.customer.application.CustomerService;
import com.aquaflow.customer.order.application.OrderService;
import com.aquaflow.payment.sepay.SepayDtos.PaymentRequest;
import com.aquaflow.payment.sepay.SepayDtos.Transaction;
import com.aquaflow.payment.sepay.SepayDtos.Webhook;
import com.aquaflow.shared.api.NotFoundException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.List;
import java.util.Map;

@RestController
public class SepayController {
    private final SepayService service;
    private final CustomerService customers;
    private final OrderService orders;
    private final String apiKey;

    public SepayController(SepayService service, CustomerService customers, OrderService orders,
            @Value("${app.sepay.webhook-api-key:}") String apiKey) {
        this.service = service;
        this.customers = customers;
        this.orders = orders;
        this.apiKey = apiKey == null ? "" : apiKey.trim();
    }

    /** SePay gọi khi có giao dịch; chứng thực bằng header "Authorization: Apikey &lt;key&gt;". */
    @PostMapping("/api/v1/payments/sepay/webhook")
    public ResponseEntity<Map<String, Object>> webhook(@RequestHeader(value = "Authorization", required = false) String authorization,
            @RequestBody Webhook webhook) {
        if (apiKey.isEmpty())
            return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE).body(Map.of("success", false));
        if (!validKey(authorization))
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).body(Map.of("success", false));
        return ResponseEntity.ok(Map.of("success", true, "result", service.receive(webhook)));
    }

    /** Mã thanh toán và số tiền để khách chuyển khoản cho đơn của mình. */
    @GetMapping("/api/v1/customer/orders/{id}/payment-request")
    public PaymentRequest paymentRequest(@PathVariable long id, @AuthenticationPrincipal AuthUserDetails principal) {
        customers.findActiveByUserId(principal.user().getId())
                .flatMap(customer -> orders.findByIdAndCustomerId(id, customer.id()))
                .orElseThrow(() -> new NotFoundException("Không tìm thấy đơn hàng"));
        return service.paymentRequest(id);
    }

    /** Mã thanh toán cho khách vãng lai, dùng mã theo dõi đơn như trang tra đơn. */
    @GetMapping("/api/v1/order-tracking/{token}/payment-request")
    public PaymentRequest trackedPaymentRequest(@PathVariable String token) {
        return service.paymentRequestByTrackingToken(token);
    }

    /** Giao dịch SePay đã nhận; lọc result=UNMATCHED/UNDERPAID/... để đối soát thủ công. */
    @GetMapping("/api/v1/sales/sepay-transactions")
    public List<Transaction> transactions(@RequestParam(required = false) String result) {
        return service.transactions(result);
    }

    private boolean validKey(String authorization) {
        if (authorization == null) return false;
        String value = authorization.trim();
        if (value.regionMatches(true, 0, "Apikey ", 0, 7)) value = value.substring(7).trim();
        return MessageDigest.isEqual(value.getBytes(StandardCharsets.UTF_8), apiKey.getBytes(StandardCharsets.UTF_8));
    }
}
