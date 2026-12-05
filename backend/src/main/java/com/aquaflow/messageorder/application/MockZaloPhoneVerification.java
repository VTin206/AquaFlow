package com.aquaflow.messageorder.application;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

@Component
@org.springframework.boot.autoconfigure.condition.ConditionalOnProperty(
        name = "app.message-order.zalo.phone-provider",
        havingValue = "mock",
        matchIfMissing = true)
public class MockZaloPhoneVerification implements ZaloPhoneVerification {
    private final String code;

    public MockZaloPhoneVerification(
            @Value("${app.message-order.zalo.mock-verification-code:}") String code,
            @Value("${app.message-order.zalo.mode:mock}") String mode,
            org.springframework.core.env.Environment environment) {
        this.code = "mock".equals(mode) && !environment.matchesProfiles("prod") ? code : "";
    }

    /**
     * Disabled by default. Configure only in an isolated test/demo environment; real deployment
     * needs a trusted verification provider.
     */
    public java.util.Optional<String> begin(String phone) {
        return code.isBlank() ? java.util.Optional.empty() : java.util.Optional.of("mock");
    }

    public boolean verify(String challengeId, String provided) {
        return "mock".equals(challengeId) && !code.isBlank() && code.equals(provided);
    }
}
