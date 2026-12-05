package com.aquaflow.messageorder.application;

import com.fasterxml.jackson.databind.JsonNode;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

import java.time.Duration;
import java.util.Optional;

@Component
@ConditionalOnProperty(name = "app.message-order.zalo.phone-provider", havingValue = "twilio")
public class TwilioZaloPhoneVerification implements ZaloPhoneVerification {
    private final RestClient client;
    private final String serviceSid;

    public TwilioZaloPhoneVerification(
            @Value("${app.message-order.zalo.twilio-service-sid:}") String serviceSid,
            @Value("${app.message-order.zalo.twilio-account-sid:}") String accountSid,
            @Value("${app.message-order.zalo.twilio-auth-token:}") String token) {
        if (!serviceSid.matches("VA[0-9a-fA-F]{32}")
                || !accountSid.matches("AC[0-9a-fA-F]{32}")
                || token.isBlank()) {
            throw new IllegalArgumentException(
                    "Twilio Verify service SID, account SID and auth token are required");
        }
        this.serviceSid = serviceSid;
        var factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(Duration.ofSeconds(2));
        factory.setReadTimeout(Duration.ofSeconds(3));
        client =
                RestClient.builder()
                        .baseUrl("https://verify.twilio.com")
                        .requestFactory(factory)
                        .defaultHeaders(headers -> headers.setBasicAuth(accountSid, token))
                        .build();
    }

    @Override
    public Optional<String> begin(String phone) {
        var form = new LinkedMultiValueMap<String, String>();
        form.add("To", "+84" + phone.substring(1));
        form.add("Channel", "sms");
        return request("Verifications", form)
                .filter(response -> "pending".equals(response.path("status").asText()))
                .map(response -> response.path("sid").asText())
                .filter(sid -> sid.matches("VE[0-9a-fA-F]{32}"));
    }

    @Override
    public boolean verify(String challengeId, String code) {
        var form = new LinkedMultiValueMap<String, String>();
        form.add("VerificationSid", challengeId);
        form.add("Code", code);
        return request("VerificationCheck", form)
                .map(response -> "approved".equals(response.path("status").asText()))
                .orElse(false);
    }

    private Optional<JsonNode> request(String endpoint, LinkedMultiValueMap<String, String> form) {
        try {
            return Optional.ofNullable(
                    client.post()
                            .uri("/v2/Services/{sid}/" + endpoint, serviceSid)
                            .contentType(MediaType.APPLICATION_FORM_URLENCODED)
                            .body(form)
                            .retrieve()
                            .body(JsonNode.class));
        } catch (RestClientException exception) {
            return Optional.empty();
        }
    }
}
