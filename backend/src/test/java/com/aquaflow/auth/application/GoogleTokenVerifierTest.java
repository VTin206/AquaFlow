package com.aquaflow.auth.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.RSASSASigner;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;

import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.interfaces.RSAPublicKey;
import java.time.Instant;
import java.util.Date;
import java.util.function.Consumer;

class GoogleTokenVerifierTest {
    private static final String CLIENT_ID = "aquaflow-test.apps.googleusercontent.com";
    private static KeyPair google;
    private static KeyPair attacker;

    @BeforeAll
    static void keys() throws Exception {
        KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
        generator.initialize(2048);
        google = generator.generateKeyPair();
        attacker = generator.generateKeyPair();
    }

    private static GoogleTokenVerifier verifier() {
        NimbusJwtDecoder decoder = NimbusJwtDecoder.withPublicKey((RSAPublicKey) google.getPublic()).build();
        decoder.setJwtValidator(GoogleTokenVerifier.validator(CLIENT_ID));
        return new GoogleTokenVerifier(CLIENT_ID, decoder);
    }

    private static String token(KeyPair key, Consumer<JWTClaimsSet.Builder> change) throws Exception {
        JWTClaimsSet.Builder claims = new JWTClaimsSet.Builder()
                .issuer("https://accounts.google.com")
                .audience(CLIENT_ID)
                .subject("google-sub-1")
                .claim("email", "lan@gmail.com")
                .claim("email_verified", true)
                .claim("name", "Nguyễn Lan")
                .issueTime(new Date())
                .expirationTime(Date.from(Instant.now().plusSeconds(600)));
        change.accept(claims);
        SignedJWT jwt = new SignedJWT(new JWSHeader(JWSAlgorithm.RS256), claims.build());
        jwt.sign(new RSASSASigner(key.getPrivate()));
        return jwt.serialize();
    }

    @Test
    void acceptsAGoogleSignedTokenForThisClient() throws Exception {
        var identity = verifier().verify(token(google, claims -> {}));
        assertThat(identity.subject()).isEqualTo("google-sub-1");
        assertThat(identity.email()).isEqualTo("lan@gmail.com");
        assertThat(identity.emailVerified()).isTrue();
        assertThat(identity.name()).isEqualTo("Nguyễn Lan");
        // Google cũng phát hành token với iss không có https://.
        assertThat(verifier().verify(token(google, claims -> claims.issuer("accounts.google.com"))).subject())
                .isEqualTo("google-sub-1");
    }

    @Test
    void rejectsForgedExpiredOrMisdirectedTokens() throws Exception {
        GoogleTokenVerifier verifier = verifier();
        for (String bad : new String[] {
                token(attacker, claims -> {}),
                token(google, claims -> claims.expirationTime(Date.from(Instant.now().minusSeconds(600)))),
                token(google, claims -> claims.audience("another-app.apps.googleusercontent.com")),
                token(google, claims -> claims.issuer("https://evil.example.com")),
                "not-a-jwt"}) {
            assertThatThrownBy(() -> verifier.verify(bad)).isInstanceOf(InvalidCredentialsException.class);
        }
    }

    @Test
    void unverifiedEmailIsReported() throws Exception {
        assertThat(verifier().verify(token(google, claims -> claims.claim("email_verified", false))).emailVerified())
                .isFalse();
    }

    @Test
    void isDisabledWithoutClientId() {
        assertThat(new GoogleTokenVerifier(" ").enabled()).isFalse();
        assertThat(new GoogleTokenVerifier(CLIENT_ID).enabled()).isTrue();
    }
}
