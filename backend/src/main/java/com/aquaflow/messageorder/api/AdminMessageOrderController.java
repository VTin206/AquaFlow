package com.aquaflow.messageorder.api;

import com.aquaflow.messageorder.api.MessageOrderDtos.SendMessageRequest;
import com.aquaflow.messageorder.application.MessageOrderService;
import jakarta.validation.Valid;
import java.util.Map;
import org.springframework.context.annotation.Lazy;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/admin/message-orders")
public class AdminMessageOrderController {
    private final MessageOrderService service;

    public AdminMessageOrderController(@Lazy MessageOrderService service) {
        this.service = service;
    }

    @PostMapping("/preview")
    public ResponseEntity<?> preview(@Valid @RequestBody SendMessageRequest request) {
        var preview = service.previewManualOrder(request.content());
        if (preview.isEmpty()) {
            return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
                    .body(Map.of(
                            "message",
                            "Chưa phân tích được tin nhắn. Bạn có thể thử lại hoặc nhập đơn thủ công."));
        }
        return ResponseEntity.ok(preview.get());
    }
}
