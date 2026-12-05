package com.aquaflow.messageorder.api;

import com.aquaflow.auth.security.AuthUserDetails;
import com.aquaflow.messageorder.api.MessageOrderDtos.*;
import com.aquaflow.messageorder.application.MessageOrderService;
import com.aquaflow.shared.api.ConflictException;
import com.aquaflow.shared.api.NotFoundException;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;

import jakarta.validation.Valid;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Lazy;
import org.springframework.http.*;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;

@RestController
@RequestMapping("/api/v1/message-orders")
public class MessageOrderController {
    private final MessageOrderService service;
    private final ObjectMapper mapper;
    private final String appSecret;

    public MessageOrderController(
            @Lazy MessageOrderService service,
            ObjectMapper mapper,
            @Value("${app.message-order.zalo.app-secret:}") String appSecret) {
        this.service = service;
        this.mapper = mapper;
        this.appSecret = appSecret;
    }

    @PostMapping("/messages")
    public java.util.List<MessageResponse> send(
            @AuthenticationPrincipal AuthUserDetails principal,
            @Valid @RequestBody SendMessageRequest request) {
        return service.sendWebsite(principal.user().getId(), request.content());
    }

    @GetMapping("/messages")
    public java.util.List<MessageResponse> history(
            @AuthenticationPrincipal AuthUserDetails principal) {
        return service.websiteHistory(principal.user().getId());
    }

    @GetMapping("/drafts")
    public java.util.List<DraftResponse> drafts(
            @AuthenticationPrincipal AuthUserDetails principal) {
        return service.websiteDrafts(principal.user().getId());
    }

    @GetMapping("/drafts/{id}")
    public DraftResponse draft(
            @PathVariable Long id, @AuthenticationPrincipal AuthUserDetails principal) {
        return service.getWebsiteDraft(id, principal.user().getId());
    }

    @PutMapping("/drafts/{id}")
    public DraftResponse update(
            @PathVariable Long id,
            @AuthenticationPrincipal AuthUserDetails principal,
            @Valid @RequestBody UpdateDraftRequest request) {
        return service.updateWebsiteDraft(id, principal.user().getId(), request);
    }

    @PostMapping("/drafts/{id}/confirm")
    public ConfirmResponse confirm(
            @PathVariable Long id,
            @AuthenticationPrincipal AuthUserDetails principal,
            @Valid @RequestBody ConfirmDraftRequest review) {
        return service.confirmWebsiteDraft(id, principal.user().getId(), review);
    }

    @PostMapping("/drafts/{id}/cancel")
    public DraftResponse cancel(
            @PathVariable Long id, @AuthenticationPrincipal AuthUserDetails principal) {
        return service.cancelWebsiteDraft(id, principal.user().getId());
    }

    /**
     * Zalo OA webhook. Signature uses Zalo's SHA-256 formula over app id, exact request body,
     * timestamp and OA secret.
     */
    @PostMapping(value = "/zalo/webhook", consumes = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<Void> zaloWebhook(
            @RequestHeader(name = "X-ZEvent-Signature", required = false) String signature,
            @RequestBody String raw) {
        if (appSecret.isBlank())
            return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE).build();
        if (!validSignature(raw, signature))
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).build();
        ZaloWebhook event;
        try {
            event = mapper.readValue(raw, ZaloWebhook.class);
        } catch (JsonProcessingException exception) {
            return ResponseEntity.badRequest().build();
        }
        if (!"user_send_text".equals(event.event_name())) return ResponseEntity.ok().build();
        if (event.sender() == null
                || event.sender().id() == null
                || event.message() == null
                || event.message().msg_id() == null
                || event.message().text() == null) {
            return ResponseEntity.badRequest().build();
        }
        try {
            service.receiveZalo(
                    event.sender().id(), event.message().text(), event.message().msg_id());
        } catch (ConflictException | NotFoundException exception) {
            service.recordRejectedZaloOrder(
                    event.sender().id(), event.message().text(), event.message().msg_id());
        }
        return ResponseEntity.ok().build();
    }

    private boolean validSignature(String raw, String supplied) {
        if (supplied == null || supplied.length() > 80 || raw.length() > 32_000) return false;
        try {
            var payload = mapper.readTree(raw);
            String appId = payload.path("app_id").asText("");
            String timestamp = payload.path("timestamp").asText("");
            if (appId.isBlank() || timestamp.isBlank()) return false;
            String value = supplied.trim().replaceFirst("^mac\\s*=\\s*", "");
            byte[] expected =
                    MessageDigest.getInstance("SHA-256")
                            .digest(
                                    (appId + raw + timestamp + appSecret)
                                            .getBytes(StandardCharsets.UTF_8));
            return MessageDigest.isEqual(expected, HexFormat.of().parseHex(value));
        } catch (IllegalArgumentException | JsonProcessingException exception) {
            return false;
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("SHA-256 is unavailable", exception);
        }
    }
}
