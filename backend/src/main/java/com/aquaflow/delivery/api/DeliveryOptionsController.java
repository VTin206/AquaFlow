package com.aquaflow.delivery.api;

import com.aquaflow.customer.order.application.OrderService;
import com.aquaflow.delivery.application.DeliveryService;
import com.aquaflow.shared.api.NotFoundException;
import com.aquaflow.delivery.api.DeliveryDtos.*;
import io.swagger.v3.oas.annotations.tags.Tag;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;
import java.util.List;

@RestController
@RequestMapping("/api/v1/delivery")
@Tag(name = "Delivery options")
@SecurityRequirement(name = "bearerAuth")
public class DeliveryOptionsController {
    private final DeliveryService service;
    private final OrderService orders;
    public DeliveryOptionsController(DeliveryService service, OrderService orders) {
        this.service = service;
        this.orders = orders;
    }

    // SecurityConfig restricts these resources to ADMIN and SALES_STAFF.
    @GetMapping("/drivers")
    public List<DriverResponse> drivers() { return service.drivers(true); }

    @GetMapping("/available-orders")
    public List<AvailableOrderResponse> orders() { return service.availableOrders(true); }

    /** Khách không nhận lại đơn giao thất bại: bỏ khỏi danh sách chờ xếp chuyến. */
    @DeleteMapping("/available-orders/{orderId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void declineRedelivery(@PathVariable long orderId) {
        orders.declineRedelivery(orderId).orElseThrow(() -> new NotFoundException("Không tìm thấy đơn hàng"));
    }
}
