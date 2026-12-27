package com.aquaflow.auth;

import com.aquaflow.auth.api.dto.*;
import com.aquaflow.auth.application.*;
import com.aquaflow.auth.domain.User;
import com.aquaflow.auth.domain.UserStatus;
import com.aquaflow.auth.repository.RoleRepository;
import com.aquaflow.auth.repository.UserRepository;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;
import java.util.UUID;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import static org.assertj.core.api.Assertions.*;

@SpringBootTest(properties = "app.jwt.secret=test-test-test-test-test-test-test-test")
@AutoConfigureMockMvc
@EnabledIfEnvironmentVariable(named = "DB_URL", matches = ".+")
@Transactional
class StaffAccountsPostgresIntegrationTest {
    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired StaffAccountService staff;
    @Autowired AuthService auth;
    @Autowired UserRepository users;
    @Autowired RoleRepository roles;
    @Autowired PasswordEncoder passwords;
    private static final String PASSWORD = "Test-only-password-2026";

    @Test void salesDemoAccountIsSeededByFlyway() {
        var account = users.findByEmailIgnoreCase("aquaflow.staff.demo@example.com").orElseThrow();

        assertThat(account.getFullName()).isEqualTo("Nhân viên bán hàng demo");
        assertThat(account.getRole().getCode()).isEqualTo("SALES_STAFF");
        assertThat(account.getStatus()).isEqualTo(UserStatus.ACTIVE);
    }

    @Test void existingSalesAccountIsReadableAndKeepsItsPermissions() throws Exception {
        var account = existingSalesAccount();
        mvc.perform(get("/api/v1/admin/staff/" + account.getId()).with(user("admin").roles("ADMIN")))
            .andExpect(status().isOk()).andExpect(jsonPath("$.role").value("SALES_STAFF"))
            .andExpect(jsonPath("$.password").doesNotExist()).andExpect(jsonPath("$.passwordHash").doesNotExist());

        var login = auth.login(new LoginRequest(account.getEmail().toUpperCase(java.util.Locale.ROOT), PASSWORD));
        String token = "Bearer " + login.accessToken();
        mvc.perform(get("/api/v1/auth/me").header("Authorization", token))
            .andExpect(status().isOk()).andExpect(jsonPath("$.role").value("SALES_STAFF"));
        mvc.perform(get("/api/v1/admin/staff").header("Authorization", token)).andExpect(status().isForbidden());
        mvc.perform(get("/api/v1/delivery/trips").header("Authorization", token)).andExpect(status().isOk());
        mvc.perform(get("/api/v1/sales/orders").header("Authorization", token)).andExpect(status().isOk());
    }

    @Test void passwordResetAndDisableInvalidateExistingTokens() throws Exception {
        var account = existingSalesAccount();
        String email = account.getEmail();
        String first = auth.login(new LoginRequest(email, PASSWORD)).accessToken();
        mvc.perform(put("/api/v1/admin/staff/"+account.getId()+"/password").with(user("admin").roles("ADMIN"))
                .contentType("application/json").content("{\"password\":\"New-test-password-2026\"}")).andExpect(status().isNoContent());
        mvc.perform(get("/api/v1/auth/me").header("Authorization", "Bearer "+first)).andExpect(status().isUnauthorized());
        String second = auth.login(new LoginRequest(email, "New-test-password-2026")).accessToken();
        staff.update(account.getId(), new StaffRequests.Update("Updated", "0901234567", UserStatus.INACTIVE));
        mvc.perform(get("/api/v1/auth/me").header("Authorization", "Bearer "+second)).andExpect(status().isUnauthorized());
        staff.update(account.getId(), new StaffRequests.Update("Updated", null, UserStatus.ACTIVE));
        mvc.perform(get("/api/v1/auth/me").header("Authorization", "Bearer "+second)).andExpect(status().isUnauthorized());
        assertThat(auth.login(new LoginRequest(email, "New-test-password-2026")).user().fullName()).isEqualTo("Updated");
    }

    @Test void staffCreationIsRetiredAndLegacyResourcesStayAdminOnly() throws Exception {
        String base = "/api/v1/admin/staff";
        mvc.perform(get(base)).andExpect(status().isUnauthorized());
        mvc.perform(post(base).with(user("sales").roles("SALES_STAFF")).contentType("application/json").content("{}"))
            .andExpect(status().isForbidden());
        for (String role : new String[]{"ADMIN", "CUSTOMER", "DELIVERY_STAFF", "SALES_STAFF"}) {
            String email = UUID.randomUUID() + "@staff.test";
            mvc.perform(post(base).with(user("admin").roles("ADMIN")).contentType("application/json")
                .content(json.writeValueAsString(java.util.Map.of("fullName", "Test", "email", email, "role", role, "password", PASSWORD))))
                .andExpect(status().isMethodNotAllowed());
            assertThat(users.findByEmailIgnoreCase(email)).isEmpty();
        }
        mvc.perform(get(base+"/9223372036854775807").with(user("admin").roles("ADMIN"))).andExpect(status().isNotFound());
    }

    private User existingSalesAccount() {
        var role = roles.findByCodeIgnoreCase("SALES_STAFF").orElseThrow();
        return users.saveAndFlush(new User(role, "Staff Test", UUID.randomUUID() + "@staff.test",
            null, passwords.encode(PASSWORD), UserStatus.ACTIVE));
    }
}
