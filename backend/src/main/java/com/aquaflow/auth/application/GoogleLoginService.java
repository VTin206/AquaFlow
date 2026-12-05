package com.aquaflow.auth.application;

import com.aquaflow.auth.application.GoogleTokenVerifier.GoogleIdentity;
import com.aquaflow.auth.domain.Role;
import com.aquaflow.auth.domain.User;
import com.aquaflow.auth.domain.UserStatus;
import com.aquaflow.auth.repository.RoleRepository;
import com.aquaflow.auth.repository.UserRepository;
import com.aquaflow.customer.domain.Customer;
import com.aquaflow.customer.repository.CustomerRepository;
import com.aquaflow.shared.api.ConflictException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.security.SecureRandom;
import java.util.Base64;
import java.util.Locale;

/**
 * Đăng nhập bằng Google cho khách hàng. Tra tài khoản theo mã Google (sub); lần đầu thì liên kết với tài khoản khách
 * có cùng email (Google đã xác minh email), chưa có thì tạo tài khoản khách mới. Tài khoản nhân viên không đăng nhập
 * bằng Google để quyền quản lý chỉ đi qua mật khẩu do cửa hàng cấp.
 */
@Service
public class GoogleLoginService {

    private static final String CUSTOMER = "CUSTOMER";
    private static final SecureRandom RANDOM = new SecureRandom();

    private final GoogleTokenVerifier verifier;
    private final UserRepository users;
    private final RoleRepository roles;
    private final CustomerRepository customers;
    private final PasswordEncoder passwords;
    private final AuthService auth;

    public GoogleLoginService(GoogleTokenVerifier verifier, UserRepository users, RoleRepository roles,
            CustomerRepository customers, PasswordEncoder passwords, AuthService auth) {
        this.verifier = verifier;
        this.users = users;
        this.roles = roles;
        this.customers = customers;
        this.passwords = passwords;
        this.auth = auth;
    }

    @Transactional
    public AuthService.Session login(String idToken) {
        GoogleIdentity identity = verifier.verify(idToken);
        if (blank(identity.subject()) || blank(identity.email()) || !identity.emailVerified()) {
            throw new InvalidCredentialsException("Tài khoản Google chưa xác minh email nên chưa dùng được để đăng nhập.");
        }
        User user = users.findByGoogleSubject(identity.subject()).orElseGet(() -> linkOrCreate(identity));
        ensureCustomer(user);
        if (!user.isActive()) throw new InvalidCredentialsException("Tài khoản đã bị khóa. Vui lòng liên hệ cửa hàng.");
        return auth.startSession(user);
    }

    private User linkOrCreate(GoogleIdentity identity) {
        String email = identity.email().trim().toLowerCase(Locale.ROOT);
        return users.findByEmailIgnoreCase(email)
                .map(existing -> {
                    ensureCustomer(existing);
                    if (existing.getGoogleSubject() != null) {
                        throw new ConflictException("Email này đã liên kết với một tài khoản Google khác.");
                    }
                    existing.linkGoogle(identity.subject());
                    return existing;
                })
                .orElseGet(() -> create(identity, email));
    }

    private User create(GoogleIdentity identity, String email) {
        Role role = roles.findByCodeIgnoreCase(CUSTOMER)
                .orElseThrow(() -> new IllegalStateException("CUSTOMER role not configured"));
        String name = displayName(identity.name(), email);
        // Tài khoản Google không có mật khẩu: đặt chuỗi ngẫu nhiên không ai biết; khách muốn có mật khẩu thì dùng "Quên mật khẩu".
        User user = new User(role, name, email, null, passwords.encode(randomSecret()), UserStatus.ACTIVE);
        user.linkGoogle(identity.subject());
        users.saveAndFlush(user);
        customers.saveAndFlush(new Customer(user.getId(), name, null));
        return user;
    }

    private static void ensureCustomer(User user) {
        if (!CUSTOMER.equalsIgnoreCase(user.getRole().getCode())) {
            throw new AccessDeniedException("Tài khoản nhân viên đăng nhập bằng email và mật khẩu.");
        }
    }

    private static String displayName(String name, String email) {
        String value = blank(name) ? email.substring(0, email.indexOf('@')) : name.trim();
        return value.length() > 150 ? value.substring(0, 150) : value;
    }

    private static String randomSecret() {
        byte[] bytes = new byte[32];
        RANDOM.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    private static boolean blank(String value) {
        return value == null || value.isBlank();
    }
}
