package com.aquaflow.messageorder.application;

import com.fasterxml.jackson.databind.ObjectMapper;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;
import org.springframework.core.env.Profiles;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

import java.time.Clock;
import java.util.Locale;

/**
 * Chọn bộ phân tích tin nhắn theo {@code app.message-order.parser.provider}: {@code gemini} (mặc
 * định) hoặc {@code mock}. Thiếu {@code GEMINI_API_KEY}: profile prod dừng khi khởi động, môi trường
 * khác dùng mock và ghi cảnh báo.
 */
@Configuration
public class OrderParserConfig {
    private static final Logger log = LoggerFactory.getLogger(OrderParserConfig.class);

    @Bean("messageOrderParserProvider")
    OrderMessageParser messageOrderParserProvider(
            @Value("${app.message-order.parser.provider:gemini}") String provider,
            @Value("${app.message-order.parser.gemini.api-key:}") String apiKey,
            @Value("${app.message-order.parser.gemini.model:gemini-3.5-flash-lite}") String model,
            @Value("${app.message-order.parser.gemini.base-url:" + GeminiOrderParserProvider.DEFAULT_BASE_URL + "}")
                    String baseUrl,
            @Value("${app.message-order.parser-timeout-ms:10000}") int timeoutMillis,
            ObjectMapper mapper,
            Clock clock,
            Environment env) {
        String selected = provider.trim().toLowerCase(Locale.ROOT);
        if (selected.equals("mock")) return new MockOrderParserProvider();
        if (!selected.equals("gemini"))
            throw new IllegalStateException(
                    "app.message-order.parser.provider must be 'gemini' or 'mock', got: " + provider);
        if (apiKey.isBlank()) {
            if (env.acceptsProfiles(Profiles.of("prod")))
                throw new IllegalStateException(
                        "GEMINI_API_KEY is required when the message-order parser is gemini");
            log.warn("GEMINI_API_KEY is empty: message-order parser falls back to mock");
            return new MockOrderParserProvider();
        }
        // Timeout HTTP bằng timeout tổng của BoundedOrderParser để luồng không treo sau khi bị hủy.
        SimpleClientHttpRequestFactory http = new SimpleClientHttpRequestFactory();
        http.setConnectTimeout(Math.min(timeoutMillis, 5000));
        http.setReadTimeout(timeoutMillis);
        RestClient client = RestClient.builder().baseUrl(baseUrl).requestFactory(http).build();
        log.info("Message-order parser: Gemini model {}", model);
        return new GeminiOrderParserProvider(client, mapper, apiKey, model, clock);
    }
}
