package com.aquaflow.shared.mail;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;
import jakarta.mail.Message;
import jakarta.mail.Session;
import jakarta.mail.internet.InternetAddress;
import jakarta.mail.internet.MimeMessage;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.mail.MailAuthenticationException;
import org.springframework.mail.MailSendException;
import org.springframework.mail.SimpleMailMessage;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Deque;
import java.util.List;
import java.util.Properties;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Chạy với máy chủ HTTP giả ngay trong test, không gọi Google. */
class GmailApiMailSenderTest {
    private record Reply(int status, String body) {}

    private final MutableClock clock = new MutableClock();
    private final Deque<Reply> tokenReplies = new ArrayDeque<>();
    private final Deque<Reply> sendReplies = new ArrayDeque<>();
    private final List<String> tokenForms = new ArrayList<>();
    private final List<String> sendBodies = new ArrayList<>();
    private final List<String> bearers = new ArrayList<>();
    private HttpServer server;
    private GmailApiMailSender sender;

    @BeforeEach
    void start() throws IOException {
        server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        server.createContext("/token", exchange -> {
            tokenForms.add(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            reply(exchange, tokenReplies.isEmpty() ? token("access-" + tokenForms.size()) : tokenReplies.poll());
        });
        server.createContext("/send", exchange -> {
            bearers.add(exchange.getRequestHeaders().getFirst("Authorization"));
            sendBodies.add(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            reply(exchange, sendReplies.isEmpty() ? new Reply(200, "{\"id\":\"1\"}") : sendReplies.poll());
        });
        server.start();
        String base = "http://" + server.getAddress().getHostString() + ":" + server.getAddress().getPort();
        sender = new GmailApiMailSender(MailProviderConfig.restClient(), clock, base + "/token", base + "/send",
                "client-id", "client-secret", "refresh/token+1");
    }

    @AfterEach
    void stop() { server.stop(0); }

    @Test
    void sendsVietnameseMailAsBase64UrlMime() throws Exception {
        sender.send(mail());

        assertThat(URLDecoder.decode(tokenForms.getFirst(), StandardCharsets.UTF_8)).isEqualTo(
                "grant_type=refresh_token&client_id=client-id&client_secret=client-secret&refresh_token=refresh/token+1");
        assertThat(bearers).containsExactly("Bearer access-1");
        String raw = new ObjectMapper().readTree(sendBodies.getFirst()).path("raw").asText();
        var sent = new MimeMessage(Session.getInstance(new Properties()),
                new ByteArrayInputStream(Base64.getUrlDecoder().decode(raw)));
        assertThat(sent.getSubject()).isEqualTo("AquaFlow - Mã xác nhận đăng ký: 123456");
        assertThat(sent.getContent().toString().strip()).isEqualTo("Tổng cộng: 45.000 ₫");
        assertThat(sent.getFrom()).containsExactly(new InternetAddress("store@example.com"));
        assertThat(sent.getRecipients(Message.RecipientType.TO))
                .containsExactly(new InternetAddress("customer@example.com"));
        assertThat(sent.getSentDate()).isNotNull();
    }

    @Test
    void reusesAccessTokenUntilShortlyBeforeItExpires() {
        sender.send(mail());
        clock.advance(Duration.ofMinutes(58));
        sender.send(mail());
        assertThat(tokenForms).hasSize(1);

        clock.advance(Duration.ofMinutes(1));
        sender.send(mail());
        assertThat(bearers).containsExactly("Bearer access-1", "Bearer access-1", "Bearer access-2");
    }

    @Test
    void rejectedAccessTokenIsRenewedAndMailSentOnce() {
        sendReplies.add(new Reply(401, "{\"error\":{\"status\":\"UNAUTHENTICATED\"}}"));
        sender.send(mail());
        assertThat(bearers).containsExactly("Bearer access-1", "Bearer access-2");
    }

    @Test
    void givesUpAfterSecondRejection() {
        sendReplies.add(new Reply(401, "{}"));
        sendReplies.add(new Reply(401, "{\"error\":{\"status\":\"UNAUTHENTICATED\"}}"));
        assertThatThrownBy(() -> sender.send(mail())).isInstanceOf(MailSendException.class)
                .hasMessage("Gmail API send failed: HTTP 401 UNAUTHENTICATED");
        assertThat(sendBodies).hasSize(2);
    }

    @Test
    void expiredRefreshTokenFailsWithoutSendingOrLeakingSecrets() {
        tokenReplies.add(new Reply(400, "{\"error\":\"invalid_grant\",\"error_description\":\"client-secret\"}"));
        assertThatThrownBy(() -> sender.send(mail())).isInstanceOf(MailAuthenticationException.class)
                .hasMessage("Gmail API token request failed: HTTP 400 invalid_grant").hasNoCause();
        assertThat(sendBodies).isEmpty();
    }

    @Test
    void sendErrorsAreNotRetriedAndHideTheRecipient() {
        sendReplies.add(new Reply(403,
                "{\"error\":{\"status\":\"PERMISSION_DENIED\",\"message\":\"customer@example.com\"}}"));
        assertThatThrownBy(() -> sender.send(mail())).isInstanceOf(MailSendException.class)
                .hasMessage("Gmail API send failed: HTTP 403 PERMISSION_DENIED").hasNoCause();
        sendReplies.add(new Reply(502, "<html>customer@example.com</html>"));
        assertThatThrownBy(() -> sender.send(mail())).isInstanceOf(MailSendException.class)
                .hasMessage("Gmail API send failed: HTTP 502");
        assertThat(sendBodies).hasSize(2);
    }

    @Test
    void connectionFailureIsAMailException() {
        server.stop(0);
        assertThatThrownBy(() -> sender.send(mail())).isInstanceOf(MailAuthenticationException.class)
                .hasMessage("Gmail API token request failed: ResourceAccessException");
    }

    private static SimpleMailMessage mail() {
        var mail = new SimpleMailMessage();
        mail.setFrom("store@example.com");
        mail.setTo("customer@example.com");
        mail.setSubject("AquaFlow - Mã xác nhận đăng ký: 123456");
        mail.setText("Tổng cộng: 45.000 ₫");
        return mail;
    }

    private static Reply token(String value) {
        return new Reply(200, "{\"access_token\":\"" + value + "\",\"expires_in\":3600,\"token_type\":\"Bearer\"}");
    }

    private static void reply(com.sun.net.httpserver.HttpExchange exchange, Reply reply) throws IOException {
        byte[] body = reply.body().getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().add("Content-Type",
                reply.body().startsWith("<") ? "text/html" : "application/json");
        exchange.sendResponseHeaders(reply.status(), body.length);
        exchange.getResponseBody().write(body);
        exchange.close();
    }

    private static final class MutableClock extends Clock {
        private Instant now = Instant.parse("2026-01-01T00:00:00Z");
        void advance(Duration step) { now = now.plus(step); }
        @Override public ZoneId getZone() { return ZoneOffset.UTC; }
        @Override public Clock withZone(ZoneId zone) { return this; }
        @Override public Instant instant() { return now; }
    }
}
