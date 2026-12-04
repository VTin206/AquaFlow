package com.aquaflow.messageorder.application;

import com.fasterxml.jackson.databind.JsonNode;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

import java.time.Duration;
import java.util.Map;

@Component
@ConditionalOnProperty(name = "app.message-order.zalo.mode", havingValue = "live")
public class ZaloOpenApiMessageAdapter implements ZaloMessageAdapter {
    private static final Logger log = LoggerFactory.getLogger(ZaloOpenApiMessageAdapter.class);
    private final RestClient client;

    public ZaloOpenApiMessageAdapter(
            @Value("${app.message-order.zalo.access-token:}") String token) {
        if (token.isBlank())
            throw new IllegalArgumentException("Zalo live mode requires an OA access token");
        var factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(Duration.ofSeconds(2));
        factory.setReadTimeout(Duration.ofSeconds(3));
        client =
                RestClient.builder()
                        .requestFactory(factory)
                        .baseUrl("https://openapi.zalo.me")
                        .defaultHeader("access_token", token)
                        .build();
    }

    @Override
    public void sendText(String externalUserId, String text) {
        // Split long summaries to fit the Zalo text limit while preserving Unicode characters.
        int offset = 0;
        while (offset < text.length()) {
            int end =
                    text.offsetByCodePoints(
                            offset, Math.min(1900, text.codePointCount(offset, text.length())));
            if (!sendPart(externalUserId, text.substring(offset, end))) return;
            offset = end;
        }
    }

    private boolean sendPart(String externalUserId, String text) {
        try {
            JsonNode response =
                    client.post()
                            .uri("/v3.0/oa/message/cs")
                            .contentType(MediaType.APPLICATION_JSON)
                            .body(
                                    Map.of(
                                            "recipient",
                                            Map.of("user_id", externalUserId),
                                            "message",
                                            Map.of("text", text)))
                            .retrieve()
                            .body(JsonNode.class);
            if (response != null && response.path("error").asInt(-1) == 0) return true;
            log.warn("Zalo rejected an outbound reply");
        } catch (RestClientException exception) {
            log.warn("Unable to deliver Zalo reply ({})", exception.getClass().getSimpleName());
        }
        return false;
    }
}
