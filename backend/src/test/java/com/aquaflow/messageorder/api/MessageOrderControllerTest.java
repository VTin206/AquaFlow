package com.aquaflow.messageorder.api;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

import com.aquaflow.messageorder.application.MessageOrderService;
import com.fasterxml.jackson.databind.ObjectMapper;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.HexFormat;

class MessageOrderControllerTest {
    @Test
    void validatesOfficialZaloSignatureBeforeProcessingEvent() throws Exception {
        String secret = "secret-for-test";
        String body =
                "{\"app_id\":\"app-1\",\"timestamp\":\"12345\",\"event_name\":\"user_send_text\",\"sender\":{\"id\":\"user-1\"},\"message\":{\"msg_id\":\"msg-1\",\"text\":\"hello\"}}";
        MessageOrderService service = mock(MessageOrderService.class);
        MessageOrderController controller =
                new MessageOrderController(service, new ObjectMapper(), secret);
        String signature =
                "mac="
                        + HexFormat.of()
                                .formatHex(
                                        MessageDigest.getInstance("SHA-256")
                                                .digest(
                                                        ("app-1" + body + "12345" + secret)
                                                                .getBytes(StandardCharsets.UTF_8)));
        assertThat(controller.zaloWebhook(signature, body).getStatusCode())
                .isEqualTo(HttpStatus.OK);
        verify(service).receiveZalo("user-1", "hello", "msg-1");
        assertThat(controller.zaloWebhook("mac=bad", body).getStatusCode())
                .isEqualTo(HttpStatus.UNAUTHORIZED);
        verifyNoMoreInteractions(service);
    }

    @Test
    void disablesWebhookUntilSecretIsConfigured() {
        MessageOrderController controller =
                new MessageOrderController(mock(MessageOrderService.class), new ObjectMapper(), "");
        assertThat(controller.zaloWebhook("mac=anything", "{}").getStatusCode())
                .isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
    }
}
