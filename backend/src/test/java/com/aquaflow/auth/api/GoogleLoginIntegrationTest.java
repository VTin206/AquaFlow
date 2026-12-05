package com.aquaflow.auth.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.cookie;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.aquaflow.auth.application.GoogleTokenVerifier;
import com.aquaflow.auth.application.GoogleTokenVerifier.GoogleIdentity;
import com.aquaflow.auth.application.InvalidCredentialsException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import java.util.UUID;

/** Đăng nhập bằng Google trên PostgreSQL; bộ kiểm tra token Google được thay bằng mock (chữ ký có test riêng). */
@EnabledIfEnvironmentVariable(named = "DB_URL", matches = ".+")
@SpringBootTest(properties = "app.jwt.secret=test-test-test-test-test-test-test-test")
@AutoConfigureMockMvc
class GoogleLoginIntegrationTest {
    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @Autowired PasswordEncoder passwords;
    @MockitoBean GoogleTokenVerifier verifier;

    private final String suffix = UUID.randomUUID().toString().substring(0, 8);

    @BeforeEach
    void enable() {
        jdbc.update("INSERT INTO roles (code, name) VALUES ('ADMIN', 'Administrator') ON CONFLICT (code) DO NOTHING");
        when(verifier.enabled()).thenReturn(true);
        when(verifier.clientId()).thenReturn("client.apps.googleusercontent.com");
    }

    private void googleSays(String token, String subject, String email, boolean verified) {
        when(verifier.verify(token)).thenReturn(new GoogleIdentity(subject, email, verified, "Khách Google"));
    }

    private ResultActions login(String token) throws Exception {
        return mvc.perform(post("/api/v1/auth/google")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"credential\":\"" + token + "\"}"));
    }

    private long user(String role, String email, String status) {
        long id = jdbc.queryForObject(
                "INSERT INTO users (role_id, full_name, email, password_hash, status) SELECT id, 'Có sẵn', ?, ?, ?"
                        + " FROM roles WHERE code = ? RETURNING id",
                Long.class, email, passwords.encode("Password123!"), status, role);
        if (role.equals("CUSTOMER")) jdbc.update("INSERT INTO customers (user_id, full_name) VALUES (?, 'Có sẵn')", id);
        return id;
    }

    private Long count(String sql, Object... args) {
        return jdbc.queryForObject(sql, Long.class, args);
    }

    @Test
    void firstGoogleLoginCreatesACustomerAndLaterLoginsReuseIt() throws Exception {
        String email = "new-" + suffix + "@gmail.com";
        String subject = "sub-new-" + suffix;
        googleSays("t1", subject, email, true);
        googleSays("t2", subject, email.toUpperCase(), true);

        login("t1").andExpect(status().isOk())
                .andExpect(jsonPath("$.accessToken").isNotEmpty())
                .andExpect(jsonPath("$.user.role").value("CUSTOMER"))
                .andExpect(jsonPath("$.user.email").value(email))
                .andExpect(jsonPath("$.user.fullName").value("Khách Google"))
                .andExpect(cookie().httpOnly(AuthController.REFRESH_COOKIE, true));
        long id = count("SELECT id FROM users WHERE google_subject = ?", subject);
        assertThat(count("SELECT count(*) FROM customers WHERE user_id = ?", id)).isEqualTo(1);

        login("t2").andExpect(status().isOk()).andExpect(jsonPath("$.user.id").value(id));
        assertThat(count("SELECT count(*) FROM users WHERE lower(email) = ?", email)).isEqualTo(1);
    }

    @Test
    void linksAnExistingCustomerWithTheSameEmailAndKeepsPasswordLogin() throws Exception {
        String email = "lan-" + suffix + "@gmail.com";
        long id = user("CUSTOMER", email, "ACTIVE");
        googleSays("t", "sub-lan-" + suffix, email, true);

        login("t").andExpect(status().isOk()).andExpect(jsonPath("$.user.id").value(id));
        assertThat(jdbc.queryForObject("SELECT google_subject FROM users WHERE id = ?", String.class, id))
                .isEqualTo("sub-lan-" + suffix);
        mvc.perform(post("/api/v1/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"" + email + "\",\"password\":\"Password123!\"}"))
                .andExpect(status().isOk());
    }

    @Test
    void staffLockedUnverifiedAndAlreadyLinkedAccountsAreRefused() throws Exception {
        String staff = "staff-" + suffix + "@aquaflow.vn";
        long staffId = user("ADMIN", staff, "ACTIVE");
        googleSays("staff", "sub-staff-" + suffix, staff, true);
        login("staff").andExpect(status().isForbidden());
        assertThat(jdbc.queryForObject("SELECT google_subject FROM users WHERE id = ?", String.class, staffId)).isNull();

        String locked = "locked-" + suffix + "@gmail.com";
        long lockedId = user("CUSTOMER", locked, "INACTIVE");
        googleSays("locked", "sub-locked-" + suffix, locked, true);
        login("locked").andExpect(status().isUnauthorized());
        assertThat(jdbc.queryForObject("SELECT google_subject FROM users WHERE id = ?", String.class, lockedId)).isNull();

        String unverified = "unverified-" + suffix + "@gmail.com";
        googleSays("unverified", "sub-unverified-" + suffix, unverified, false);
        login("unverified").andExpect(status().isUnauthorized());
        assertThat(count("SELECT count(*) FROM users WHERE email = ?", unverified)).isZero();

        String linked = "linked-" + suffix + "@gmail.com";
        long linkedId = user("CUSTOMER", linked, "ACTIVE");
        jdbc.update("UPDATE users SET google_subject = ? WHERE id = ?", "sub-first-" + suffix, linkedId);
        googleSays("other", "sub-second-" + suffix, linked, true);
        login("other").andExpect(status().isConflict());

        when(verifier.verify("forged")).thenThrow(new InvalidCredentialsException("bad token"));
        login("forged").andExpect(status().isUnauthorized());
        login("").andExpect(status().isBadRequest());
    }

    @Test
    void reportsWhetherGoogleSignInIsConfigured() throws Exception {
        mvc.perform(get("/api/v1/auth/google")).andExpect(status().isOk())
                .andExpect(jsonPath("$.enabled").value(true))
                .andExpect(jsonPath("$.clientId").value("client.apps.googleusercontent.com"));
        when(verifier.enabled()).thenReturn(false);
        mvc.perform(get("/api/v1/auth/google")).andExpect(status().isOk())
                .andExpect(jsonPath("$.enabled").value(false))
                .andExpect(jsonPath("$.clientId").doesNotExist());
        login("anything").andExpect(status().isServiceUnavailable());
    }
}
