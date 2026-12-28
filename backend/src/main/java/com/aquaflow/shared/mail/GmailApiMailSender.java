package com.aquaflow.shared.mail;

import com.fasterxml.jackson.databind.JsonNode;
import jakarta.mail.MessagingException;
import jakarta.mail.internet.MimeMessage;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.MediaType;
import org.springframework.mail.MailAuthenticationException;
import org.springframework.mail.MailException;
import org.springframework.mail.MailPreparationException;
import org.springframework.mail.MailSendException;
import org.springframework.mail.javamail.JavaMailSenderImpl;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.util.Base64;
import java.util.Date;
import java.util.Map;

/**
 * Gửi thư qua Gmail API (HTTPS) thay cho SMTP, dùng ở nơi chặn cổng SMTP như Railway gói Free/Hobby.
 * Vẫn là {@code JavaMailSender} nên nơi gửi thư không cần biết đang dùng cách nào.
 *
 * <p>Thông báo lỗi chỉ chứa mã HTTP và mã lỗi của Google, không chứa địa chỉ email, nội dung thư hay token.
 */
public class GmailApiMailSender extends JavaMailSenderImpl {
    static final String TOKEN_URL = "https://oauth2.googleapis.com/token";
    static final String SEND_URL = "https://gmail.googleapis.com/gmail/v1/users/me/messages/send";
    private static final long EXPIRY_MARGIN_SECONDS = 60;
    private static final Logger log = LoggerFactory.getLogger(GmailApiMailSender.class);

    private final RestClient client;
    private final Clock clock;
    private final String tokenUrl;
    private final String sendUrl;
    private final String clientId;
    private final String clientSecret;
    private final String refreshToken;
    private String accessToken;
    private Instant accessTokenExpiresAt = Instant.MIN;

    GmailApiMailSender(RestClient client, Clock clock, String tokenUrl, String sendUrl,
            String clientId, String clientSecret, String refreshToken) {
        this.client = client;
        this.clock = clock;
        this.tokenUrl = tokenUrl;
        this.sendUrl = sendUrl;
        this.clientId = clientId;
        this.clientSecret = clientSecret;
        this.refreshToken = refreshToken;
        setDefaultEncoding(StandardCharsets.UTF_8.name());
    }

    @Override
    protected void doSend(MimeMessage[] messages, Object[] originalMessages) throws MailException {
        for (MimeMessage message : messages) {
            String raw = encode(message);
            try {
                post(raw);
            } catch (MailException failure) {
                // Nơi gọi chỉ ghi cảnh báo chung, nên ghi lý do ở đây để biết khi nào phải lấy lại refresh token.
                log.warn("{}", failure.getMessage());
                throw failure;
            }
        }
    }

    private static String encode(MimeMessage message) {
        try {
            if (message.getSentDate() == null) message.setSentDate(new Date());
            message.saveChanges();
            var bytes = new ByteArrayOutputStream();
            message.writeTo(bytes);
            return Base64.getUrlEncoder().encodeToString(bytes.toByteArray());
        } catch (MessagingException | IOException failure) {
            throw new MailPreparationException("Could not build the email", failure);
        }
    }

    private void post(String raw) {
        String token = accessToken();
        try {
            send(raw, token);
        } catch (RestClientResponseException rejected) {
            if (rejected.getStatusCode().value() != 401) throw sendFailure(rejected);
            // Access token bị thu hồi trước hạn: xin token mới và thử lại đúng một lần. 401 nghĩa là thư chưa được gửi.
            forget(token);
            try {
                send(raw, accessToken());
            } catch (RestClientException again) {
                throw sendFailure(again);
            }
        } catch (RestClientException failure) {
            throw sendFailure(failure);
        }
    }

    private void send(String raw, String token) {
        client.post().uri(sendUrl)
                .headers(headers -> headers.setBearerAuth(token))
                .contentType(MediaType.APPLICATION_JSON)
                .body(Map.of("raw", raw))
                .retrieve()
                .toBodilessEntity();
    }

    private synchronized String accessToken() {
        if (accessToken != null && clock.instant().isBefore(accessTokenExpiresAt)) return accessToken;
        var form = new LinkedMultiValueMap<String, String>();
        form.add("grant_type", "refresh_token");
        form.add("client_id", clientId);
        form.add("client_secret", clientSecret);
        form.add("refresh_token", refreshToken);
        JsonNode response;
        try {
            response = client.post().uri(tokenUrl)
                    .contentType(MediaType.APPLICATION_FORM_URLENCODED)
                    .body(form)
                    .retrieve()
                    .body(JsonNode.class);
        } catch (RestClientException failure) {
            throw new MailAuthenticationException("Gmail API token request failed: " + reason(failure));
        }
        String token = response == null ? "" : response.path("access_token").asText("");
        if (token.isBlank()) throw new MailAuthenticationException("Gmail API token response has no access token");
        accessToken = token;
        accessTokenExpiresAt = clock.instant()
                .plusSeconds(response.path("expires_in").asLong(0) - EXPIRY_MARGIN_SECONDS);
        return token;
    }

    /** Chỉ bỏ đúng token vừa bị từ chối; luồng khác có thể đã xin được token mới. */
    private synchronized void forget(String rejected) {
        if (rejected.equals(accessToken)) accessToken = null;
    }

    private static MailSendException sendFailure(RestClientException failure) {
        return new MailSendException("Gmail API send failed: " + reason(failure));
    }

    private static String reason(RestClientException failure) {
        if (!(failure instanceof RestClientResponseException response)) return failure.getClass().getSimpleName();
        String code = "";
        try {
            JsonNode error = response.getResponseBodyAs(JsonNode.class).path("error");
            // OAuth trả {"error":"invalid_grant"}; Gmail trả {"error":{"status":"PERMISSION_DENIED"}}.
            code = error.isTextual() ? error.asText() : error.path("status").asText("");
        } catch (RuntimeException notJson) {
            // Không đọc được thân phản hồi thì chỉ báo mã HTTP.
        }
        String status = "HTTP " + response.getStatusCode().value();
        return code.matches("[A-Za-z_]{1,40}") ? status + " " + code : status;
    }
}
