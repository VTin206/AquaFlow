package com.aquaflow.customer;

import com.aquaflow.auth.api.dto.LoginRequest;
import com.aquaflow.auth.api.dto.RegisterRequest;
import com.aquaflow.auth.application.AuthService;
import com.aquaflow.auth.application.CustomerRegistrationService;
import com.aquaflow.auth.application.InvalidCredentialsException;
import com.aquaflow.auth.application.InvalidRefreshTokenException;
import com.aquaflow.auth.domain.User;
import com.aquaflow.auth.domain.UserStatus;
import com.aquaflow.auth.repository.RoleRepository;
import com.aquaflow.auth.repository.UserRepository;
import com.aquaflow.auth.security.AuthUserDetails;
import com.aquaflow.customer.domain.Customer;
import com.aquaflow.customer.repository.CustomerRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = "app.jwt.secret=test-test-test-test-test-test-test-test")
@AutoConfigureMockMvc
@EnabledIfEnvironmentVariable(named = "DB_URL", matches = ".+")
@Transactional
class CustomerWebAccountIntegrationTest {

    private static final String PASSWORD = "Customer-test-2026";
    private static final String PROFILE = "/api/v1/customer/account/profile";

    @Autowired MockMvc mvc;
    @Autowired CustomerRegistrationService registration;
    @Autowired AuthService auth;
    @Autowired UserRepository users;
    @Autowired RoleRepository roles;
    @Autowired CustomerRepository customers;
    @Autowired JdbcTemplate jdbc;

    private AuthUserDetails admin;
    private LoginRequest login;
    private long customerId;

    @BeforeEach
    void setUp() {
        jdbc.update("INSERT INTO roles(code,name) VALUES ('ADMIN','Administrator') ON CONFLICT (code) DO NOTHING");
        admin = new AuthUserDetails(users.saveAndFlush(new User(roles.findByCodeIgnoreCase("ADMIN").orElseThrow(),
                "Lock owner", UUID.randomUUID() + "@lock.test", null, "unused", UserStatus.ACTIVE)));
        login = new LoginRequest(UUID.randomUUID() + "@lock.test", PASSWORD);
        long userId = registration.register(new RegisterRequest("Khách khóa", login.email(), "0971111177", PASSWORD)).id();
        customerId = customers.findByUserId(userId).orElseThrow().getId();
    }

    @Test
    void lockEndsSessionsAndBlocksSignInUntilUnlocked() throws Exception {
        var session = auth.startSession(login);
        String token = "Bearer " + session.response().accessToken();
        mvc.perform(get(PROFILE).header("Authorization", token)).andExpect(status().isOk());

        change("lock").andExpect(status().isNoContent());
        mvc.perform(get(PROFILE).header("Authorization", token)).andExpect(status().isUnauthorized());
        assertThatThrownBy(() -> auth.refresh(session.refreshToken())).isInstanceOf(InvalidRefreshTokenException.class);
        assertThatThrownBy(() -> auth.login(login)).isInstanceOf(InvalidCredentialsException.class);
        assertThat(customers.findById(customerId).orElseThrow().isActive()).isTrue();

        change("unlock").andExpect(status().isNoContent());
        // Phiên cũ không sống lại; khách đăng nhập lại bằng mật khẩu cũ.
        mvc.perform(get(PROFILE).header("Authorization", token)).andExpect(status().isUnauthorized());
        assertThat(auth.login(login).accessToken()).isNotBlank();
    }

    @Test
    void repeatedCallsAreIdempotentAndLogOnce() throws Exception {
        change("unlock").andExpect(status().isNoContent());
        change("lock").andExpect(status().isNoContent());
        change("lock").andExpect(status().isNoContent());
        change("unlock").andExpect(status().isNoContent());
        assertThat(jdbc.queryForList("SELECT reason FROM audit_logs WHERE entity_type='CUSTOMER' AND entity_id=? AND actor_id=? ORDER BY id",
                String.class, customerId, admin.user().getId()))
                .isEqualTo(List.of("Khóa tài khoản đăng nhập", "Mở khóa tài khoản đăng nhập"));
    }

    @Test
    void onlyOwnerCanLock() throws Exception {
        String url = "/api/v1/admin/customers/" + customerId + "/account/lock";
        mvc.perform(post(url)).andExpect(status().isUnauthorized());
        for (String role : List.of("SALES_STAFF", "DELIVERY_STAFF", "CUSTOMER"))
            mvc.perform(post(url).with(user("other").roles(role))).andExpect(status().isForbidden());
        assertThat(auth.login(login).accessToken()).isNotBlank();
    }

    @Test
    void refusesCustomersWithoutCustomerAccount() throws Exception {
        long walkIn = customers.saveAndFlush(new Customer("Khách quầy", null)).getId();
        long ownerProfile = customers.saveAndFlush(new Customer(admin.user().getId(), "Chủ đặt thử", null)).getId();
        for (long id : new long[]{walkIn, ownerProfile})
            mvc.perform(post("/api/v1/admin/customers/" + id + "/account/lock").with(user(admin))).andExpect(status().isConflict());
        mvc.perform(post("/api/v1/admin/customers/9223372036854775807/account/lock").with(user(admin))).andExpect(status().isNotFound());
        assertThat(users.findById(admin.user().getId()).orElseThrow().isActive()).isTrue();
    }

    @Test
    void deletesUnusedAccountForGoodAndFreesTheEmail() throws Exception {
        var session = auth.startSession(login);
        long userId = customers.findById(customerId).orElseThrow().getUserId();
        jdbc.update("INSERT INTO customer_addresses(customer_id,recipient_name,recipient_phone,address_line) VALUES (?,'A','0971111177','1 Lê Lợi')", customerId);
        jdbc.update("INSERT INTO audit_logs(actor_id,action,entity_type,entity_id,reason) VALUES (?,'create','CUSTOMER_ADDRESS',1,'by-customer')", userId);

        delete(customerId).andExpect(status().isNoContent());

        mvc.perform(get(PROFILE).header("Authorization", "Bearer " + session.response().accessToken())).andExpect(status().isUnauthorized());
        assertThatThrownBy(() -> auth.login(login)).isInstanceOf(InvalidCredentialsException.class);
        for (String count : List.of("SELECT COUNT(*) FROM customers WHERE id=" + customerId, "SELECT COUNT(*) FROM users WHERE id=" + userId,
                "SELECT COUNT(*) FROM customer_addresses WHERE customer_id=" + customerId, "SELECT COUNT(*) FROM refresh_tokens WHERE user_id=" + userId))
            assertThat(jdbc.queryForObject(count, Long.class)).as(count).isZero();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM audit_logs WHERE reason='by-customer' AND actor_id IS NULL", Long.class)).isEqualTo(1);
        assertThat(jdbc.queryForList("SELECT reason FROM audit_logs WHERE entity_type='CUSTOMER' AND entity_id=? AND actor_id=?",
                String.class, customerId, admin.user().getId())).isEqualTo(List.of("Xóa vĩnh viễn tài khoản khách"));
        delete(customerId).andExpect(status().isNotFound());
        assertThat(registration.register(new RegisterRequest("Khách mới", login.email(), "0971111177", PASSWORD)).id()).isNotEqualTo(userId);
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "INSERT INTO orders(customer_id,channel,order_code,fulfillment_type,status) VALUES (:c,'WEB','DEL-TEST-1','DELIVERY','CANCELLED')",
            "INSERT INTO deposit_transactions(customer_id,direction,amount,created_by) VALUES (:c,'COLLECT',50000,:a)",
            "INSERT INTO bottle_transactions(customer_id,bottle_type_id,movement,quantity,performed_by) VALUES (:c,:b,'GIVE',1,:a)",
            "INSERT INTO chat_messages(channel,customer_id,direction,content) VALUES ('WEBSITE',:c,'INBOUND','2 bình')",
            "INSERT INTO order_drafts(channel,customer_id,expires_at) VALUES ('WEBSITE',:c,now())",
            "INSERT INTO customer_channels(channel,external_user_id,customer_id) VALUES ('ZALO','delete-test',:c)"})
    void refusesToDeleteCustomersWithHistory(String insert) throws Exception {
        long bottle = jdbc.queryForObject("INSERT INTO bottle_types(name) VALUES ('Delete test') RETURNING id", Long.class);
        jdbc.update(insert.replace(":c", "" + customerId).replace(":a", "" + admin.user().getId()).replace(":b", "" + bottle));
        delete(customerId).andExpect(status().isConflict());
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM customers WHERE id=?", Long.class, customerId)).isEqualTo(1);
        assertThat(auth.login(login).accessToken()).isNotBlank();
    }

    /** Dữ liệu không nằm trong danh sách kiểm tra vẫn bị khóa ngoại chặn và trả về 409 có lý do, không phải lỗi 500. */
    @Test
    void foreignKeyIsTheLastGuardWhenDeleting() throws Exception {
        jdbc.update("INSERT INTO orders(created_by,channel,order_code,fulfillment_type) VALUES (?,'WEB','DEL-TEST-2','DELIVERY')",
                customers.findById(customerId).orElseThrow().getUserId());
        delete(customerId).andExpect(status().isConflict())
                .andExpect(jsonPath("$.message", containsString("không xóa được")));
    }

    @Test
    void onlyOwnerCanDeleteAndOnlyCustomerAccounts() throws Exception {
        String url = "/api/v1/admin/customers/" + customerId + "/account";
        mvc.perform(MockMvcRequestBuilders.delete(url)).andExpect(status().isUnauthorized());
        for (String role : List.of("SALES_STAFF", "DELIVERY_STAFF", "CUSTOMER"))
            mvc.perform(MockMvcRequestBuilders.delete(url).with(user("other").roles(role))).andExpect(status().isForbidden());
        long walkIn = customers.saveAndFlush(new Customer("Khách quầy", null)).getId();
        long ownerProfile = customers.saveAndFlush(new Customer(admin.user().getId(), "Chủ đặt thử", null)).getId();
        delete(walkIn).andExpect(status().isConflict());
        delete(ownerProfile).andExpect(status().isConflict());
        assertThat(users.findById(admin.user().getId())).isPresent();
        assertThat(auth.login(login).accessToken()).isNotBlank();
    }

    private org.springframework.test.web.servlet.ResultActions delete(long id) throws Exception {
        return mvc.perform(MockMvcRequestBuilders.delete("/api/v1/admin/customers/" + id + "/account").with(user(admin)));
    }

    private org.springframework.test.web.servlet.ResultActions change(String action) throws Exception {
        return mvc.perform(post("/api/v1/admin/customers/" + customerId + "/account/" + action).with(user(admin)));
    }
}
