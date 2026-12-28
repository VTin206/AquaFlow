package com.aquaflow.shared.mail;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

import java.net.http.HttpClient;
import java.time.Clock;
import java.time.Duration;

/**
 * Chọn cách gửi thư theo {@code app.mail.provider}: {@code smtp} (mặc định, Spring Boot tự cấu hình từ
 * {@code spring.mail.*}) hoặc {@code gmail-api}.
 */
@Configuration
public class MailProviderConfig {
    public static final String GMAIL_API = "gmail-api";
    private static final Duration TIMEOUT = Duration.ofSeconds(5);

    MailProviderConfig(@Value("${app.mail.provider:smtp}") String provider) {
        if (!provider.isBlank() && !provider.equalsIgnoreCase("smtp") && !provider.equalsIgnoreCase(GMAIL_API))
            throw new IllegalArgumentException("MAIL_PROVIDER must be 'smtp' or 'gmail-api', got: " + provider);
    }

    @Bean
    @ConditionalOnProperty(name = "app.mail.provider", havingValue = GMAIL_API)
    GmailApiMailSender gmailApiMailSender(Clock clock,
            @Value("${app.mail.gmail.client-id:}") String clientId,
            @Value("${app.mail.gmail.client-secret:}") String clientSecret,
            @Value("${app.mail.gmail.refresh-token:}") String refreshToken) {
        if (clientId.isBlank() || clientSecret.isBlank() || refreshToken.isBlank())
            throw new IllegalArgumentException("MAIL_PROVIDER=gmail-api needs GMAIL_CLIENT_ID, "
                    + "GMAIL_CLIENT_SECRET and GMAIL_REFRESH_TOKEN");
        return new GmailApiMailSender(restClient(), clock, GmailApiMailSender.TOKEN_URL, GmailApiMailSender.SEND_URL,
                clientId.trim(), clientSecret.trim(), refreshToken.trim());
    }

    // Dùng HttpClient của JDK: HttpURLConnection ném lỗi I/O khi POST gặp 401 nên không xin lại token được.
    static RestClient restClient() {
        var http = new JdkClientHttpRequestFactory(HttpClient.newBuilder().connectTimeout(TIMEOUT).build());
        http.setReadTimeout(TIMEOUT);
        return RestClient.builder().requestFactory(http).build();
    }
}
