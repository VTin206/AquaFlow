package com.aquaflow.auth.application;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.oauth2.core.DelegatingOAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2TokenValidator;
import org.springframework.security.oauth2.jose.jws.SignatureAlgorithm;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtClaimNames;
import org.springframework.security.oauth2.jwt.JwtClaimValidator;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtException;
import org.springframework.security.oauth2.jwt.JwtTimestampValidator;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.stereotype.Component;

import java.util.Collection;
import java.util.Set;

/**
 * Kiểm tra ID token do nút "Đăng nhập bằng Google" trả về: chữ ký RS256 theo khóa công khai của Google (JWKS,
 * được lưu đệm), còn hạn, đúng nơi phát hành và cấp cho đúng Client ID của cửa hàng.
 */
@Component
public class GoogleTokenVerifier {

    /** Thông tin đã kiểm chứng trong ID token. */
    public record GoogleIdentity(String subject, String email, boolean emailVerified, String name) {
    }

    static final String JWKS_URI = "https://www.googleapis.com/oauth2/v3/certs";
    static final Set<String> ISSUERS = Set.of("accounts.google.com", "https://accounts.google.com");

    private final String clientId;
    private volatile JwtDecoder decoder;

    @Autowired
    public GoogleTokenVerifier(@Value("${app.google.client-id:}") String clientId) {
        this.clientId = clientId == null ? "" : clientId.trim();
    }

    /** Dùng trong test: giải mã bằng decoder cho sẵn thay vì tải JWKS của Google. */
    GoogleTokenVerifier(String clientId, JwtDecoder decoder) {
        this(clientId);
        this.decoder = decoder;
    }

    public boolean enabled() {
        return !clientId.isEmpty();
    }

    public String clientId() {
        return clientId;
    }

    public GoogleIdentity verify(String idToken) {
        if (!enabled()) throw new IllegalStateException("Google sign-in is not configured");
        Jwt jwt;
        try {
            jwt = decoder().decode(idToken);
        } catch (JwtException exception) {
            throw new InvalidCredentialsException("Phiên đăng nhập Google không hợp lệ hoặc đã hết hạn. Vui lòng thử lại.");
        }
        return new GoogleIdentity(
                jwt.getSubject(),
                jwt.getClaimAsString("email"),
                Boolean.TRUE.equals(jwt.getClaimAsBoolean("email_verified")),
                jwt.getClaimAsString("name"));
    }

    /** Nơi phát hành là Google, token cấp cho Client ID này và còn hạn. */
    static OAuth2TokenValidator<Jwt> validator(String clientId) {
        return new DelegatingOAuth2TokenValidator<>(
                new JwtTimestampValidator(),
                new JwtClaimValidator<Object>(JwtClaimNames.ISS, issuer -> issuer != null && ISSUERS.contains(issuer.toString())),
                new JwtClaimValidator<Collection<String>>(JwtClaimNames.AUD, audience -> audience != null && audience.contains(clientId)));
    }

    private JwtDecoder decoder() {
        JwtDecoder current = decoder;
        if (current == null) {
            synchronized (this) {
                if (decoder == null) {
                    NimbusJwtDecoder built = NimbusJwtDecoder.withJwkSetUri(JWKS_URI).jwsAlgorithm(SignatureAlgorithm.RS256).build();
                    built.setJwtValidator(validator(clientId));
                    decoder = built;
                }
                current = decoder;
            }
        }
        return current;
    }
}
