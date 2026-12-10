package com.aquaflow.customer.order.api;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;

import java.util.List;
import com.aquaflow.auth.security.AuthUserDetails;
import com.aquaflow.customer.api.dto.CustomerResponse;
import com.aquaflow.customer.application.CustomerAccountService;
import com.aquaflow.customer.application.CustomerService;
import com.aquaflow.customer.order.api.dto.OrderCreateRequest;
import com.aquaflow.customer.order.api.dto.OrderResponse;
import com.aquaflow.customer.order.api.dto.GuestOrderCreateRequest;
import com.aquaflow.customer.order.application.OrderService;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import com.aquaflow.shared.api.RateLimiter;
import jakarta.servlet.http.HttpServletRequest;
import java.time.Clock;
import java.time.Duration;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/customer/orders")
@Tag(name = "Customer Orders", description = "Online customer orders")
public class CustomerOrderController {

    private static final Logger log = LoggerFactory.getLogger(CustomerOrderController.class);

    /**
     * Đơn vãng lai không cần đăng nhập: mỗi IP và mỗi số điện thoại chỉ đặt được ít đơn trong 15 phút,
     * để không ai gửi hàng loạt đơn giả giữ hết hàng trong kho.
     */
    static final int GUEST_ORDER_LIMIT = 5;

    private final OrderService orderService;
    private final CustomerService customerService;
    private final CustomerAccountService accountService;
    private final com.aquaflow.customer.order.repository.OrderQueryRepository orderQueries;
    private final RateLimiter guestLimiter;

    public CustomerOrderController(
            OrderService orderService,
            CustomerService customerService,
            CustomerAccountService accountService,
            com.aquaflow.customer.order.repository.OrderQueryRepository orderQueries,
            Clock clock) {
        this.orderService = orderService;
        this.customerService = customerService;
        this.accountService = accountService;
        this.orderQueries = orderQueries;
        this.guestLimiter = new RateLimiter(clock, Duration.ofMinutes(15), 10_000);
    }

    /** Thêm số đã trả/còn phải trả (view order_payment_balances) vào chi tiết đơn của khách. */
    private com.aquaflow.customer.order.api.dto.MyOrderResponse withBalance(OrderResponse order) {
        var balance = orderQueries.balances(java.util.List.of(order.id())).get(order.id());
        return new com.aquaflow.customer.order.api.dto.MyOrderResponse(order,
                balance == null ? java.math.BigDecimal.ZERO : balance.paid(),
                balance == null ? order.total() : balance.due());
    }

    @GetMapping
    @Operation(summary = "Get orders belonging to the current customer")
    @SecurityRequirement(name = "bearerAuth")
    public ResponseEntity<List<OrderResponse>> findMyOrders(
            @AuthenticationPrincipal AuthUserDetails principal) {

        Long userId = principal.user().getId();

        return customerService.findActiveByUserId(userId)
                .map(customer -> ResponseEntity.ok(
                        orderService.findAllByCustomerId(customer.id())))
                .orElseGet(() -> ResponseEntity.notFound().build());
    }

    @GetMapping("/{id}")
    @Operation(summary = "Get an order belonging to the current customer")
    @SecurityRequirement(name = "bearerAuth")
    public ResponseEntity<com.aquaflow.customer.order.api.dto.MyOrderResponse> findMyOrderById(
            @PathVariable Long id,
            @AuthenticationPrincipal AuthUserDetails principal) {

        Long userId = principal.user().getId();

        return customerService.findActiveByUserId(userId)
                .flatMap(customer ->
                        orderService.findByIdAndCustomerId(
                                id,
                                customer.id()))
                .map(this::withBalance)
                .map(ResponseEntity::ok)
                .orElseGet(() -> ResponseEntity.notFound().build());
    }

    @PostMapping
    @Operation(summary = "Create an online order")
    @SecurityRequirement(name = "bearerAuth")
    public ResponseEntity<OrderResponse> create(
            @Valid @RequestBody OrderCreateRequest request,
            @AuthenticationPrincipal AuthUserDetails principal) {

        Long userId = principal.user().getId();

        CustomerResponse customer =
                customerService.findOrCreateForUser(
                        userId,
                        principal.user().getFullName(),
                        principal.user().getPhone());

        OrderResponse order = orderService.createForCustomer(
                request,
                customer.id(),
                userId);

        rememberPhone(userId, request.recipientPhone());

        return ResponseEntity
                .status(HttpStatus.CREATED)
                .body(order);
    }

    /**
     * Tài khoản chưa có số điện thoại (thường tạo bằng Google) thì lưu số người nhận của đơn vào hồ sơ.
     * Đơn đã tạo xong, nên lỗi ở bước này chỉ ghi log, không làm hỏng việc đặt hàng.
     */
    private void rememberPhone(Long userId, String recipientPhone) {
        try {
            accountService.rememberPhoneIfMissing(userId, recipientPhone);
        } catch (RuntimeException e) {
            log.warn("Could not save the order phone to the customer profile of user {}", userId, e);
        }
    }

    @PostMapping("/{id}/cancel")
    @Operation(summary = "Cancel an order of the current customer while it is still pending")
    @SecurityRequirement(name = "bearerAuth")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Order cancelled"),
            @ApiResponse(responseCode = "404", description = "Order not found for this customer", content =
                    @Content(schema = @Schema(ref = "#/components/schemas/ApiError"))),
            @ApiResponse(responseCode = "409", description = "Order is no longer pending", content =
                    @Content(schema = @Schema(ref = "#/components/schemas/ApiError")))
    })
    public ResponseEntity<OrderResponse> cancel(
            @PathVariable Long id,
            @AuthenticationPrincipal AuthUserDetails principal) {

        Long userId = principal.user().getId();

        return customerService.findActiveByUserId(userId)
                .map(customer -> ResponseEntity.ok(orderService.cancelForCustomer(id, customer.id())))
                .orElseGet(() -> ResponseEntity.notFound().build());
    }

    @PostMapping("/guest")
    @Operation(summary = "Create a guest delivery order without authentication")
    @ApiResponses({
            @ApiResponse(responseCode = "201", description = "Guest order created", content =
                    @Content(mediaType = "application/json", schema = @Schema(implementation = OrderResponse.class))),
            @ApiResponse(responseCode = "400", description = "Invalid guest order request", content =
                    @Content(schema = @Schema(ref = "#/components/schemas/ApiError"))),
            @ApiResponse(responseCode = "404", description = "Active product not found", content =
                    @Content(schema = @Schema(ref = "#/components/schemas/ApiError"))),
            @ApiResponse(responseCode = "429", description = "Too many guest orders from this address or phone")
    })
    public ResponseEntity<?> createGuest(
            @Valid @RequestBody GuestOrderCreateRequest request,
            HttpServletRequest http) {

        String phone = request.recipientPhone().replaceAll("\\D", "").replaceFirst("^84", "0");
        // Kiểm cả hai trước khi tính lượt, để một yêu cầu bị chặn không làm hao lượt của khóa còn lại.
        if (guestLimiter.isLimited("guest-ip:" + http.getRemoteAddr(), GUEST_ORDER_LIMIT)
                || guestLimiter.isLimited("guest-phone:" + phone, GUEST_ORDER_LIMIT)) {
            return ResponseEntity.status(HttpStatus.TOO_MANY_REQUESTS)
                    .header("Retry-After", String.valueOf(guestLimiter.windowSeconds()))
                    .body(Map.of("message", "Bạn vừa đặt nhiều đơn liên tiếp. Vui lòng thử lại sau 15 phút "
                            + "hoặc gọi cửa hàng để đặt thêm."));
        }
        guestLimiter.record("guest-ip:" + http.getRemoteAddr());
        guestLimiter.record("guest-phone:" + phone);

        return ResponseEntity
                .status(HttpStatus.CREATED)
                .body(orderService.createForGuest(request));
    }
}
