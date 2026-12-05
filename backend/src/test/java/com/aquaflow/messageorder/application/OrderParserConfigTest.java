package com.aquaflow.messageorder.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.fasterxml.jackson.databind.ObjectMapper;

import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;

import java.time.Clock;

class OrderParserConfigTest {
    private final OrderParserConfig config = new OrderParserConfig();

    private OrderMessageParser create(String provider, String key, String... profiles) {
        MockEnvironment env = new MockEnvironment();
        env.setActiveProfiles(profiles);
        return config.messageOrderParserProvider(
                provider, key, "gemini-3.5-flash-lite", "https://gemini.test", 10000,
                new ObjectMapper(), Clock.systemUTC(), env);
    }

    @Test
    void geminiWithKeyIsSelected() {
        assertThat(create("gemini", "k")).isInstanceOf(GeminiOrderParserProvider.class);
    }

    @Test
    void mockCanBeSelectedExplicitly() {
        assertThat(create("mock", "k")).isInstanceOf(MockOrderParserProvider.class);
    }

    @Test
    void missingKeyFallsBackToMockOutsideProd() {
        assertThat(create("gemini", "", "local")).isInstanceOf(MockOrderParserProvider.class);
    }

    @Test
    void missingKeyFailsStartupInProd() {
        assertThatThrownBy(() -> create("gemini", "", "prod"))
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    void unknownProviderFails() {
        assertThatThrownBy(() -> create("openai", "k")).isInstanceOf(IllegalStateException.class);
    }
}
