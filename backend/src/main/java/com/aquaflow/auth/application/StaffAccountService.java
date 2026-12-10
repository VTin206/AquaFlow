package com.aquaflow.auth.application;

import com.aquaflow.auth.api.dto.StaffRequests;
import com.aquaflow.auth.api.dto.UserResponse;
import com.aquaflow.auth.domain.*;
import com.aquaflow.auth.repository.*;
import com.aquaflow.shared.api.*;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.util.List;

@Service
@Transactional(readOnly = true)
public class StaffAccountService {
    private static final List<String> STAFF = List.of("SALES_STAFF", "DELIVERY_STAFF");
    private final UserRepository users;
    private final PasswordEncoder passwords;
    public StaffAccountService(UserRepository users, PasswordEncoder passwords) {
        this.users = users; this.passwords = passwords;
    }
    public List<UserResponse> list() {
        return users.findByRoleCodeInOrderByIdDesc(STAFF).stream().map(StaffAccountService::view).toList();
    }
    public UserResponse get(long id) { return view(staff(id)); }
    @Transactional
    public UserResponse update(long id, StaffRequests.Update request) {
        User account = users.findForUpdateById(id).filter(u -> STAFF.contains(u.getRole().getCode()))
                .orElseThrow(() -> new NotFoundException("Staff account not found"));
        // Như xe: người đang phụ trách chuyến chưa chốt thì chưa khóa được, vì chốt chuyến cần người phụ trách còn hoạt động.
        if (account.isActive() && request.status() != UserStatus.ACTIVE) {
            users.openTripOf(id).ifPresent(trip -> {
                throw new ConflictException("Nhân viên đang phụ trách chuyến #" + trip
                        + "; hãy chốt chuyến hoặc đổi người phụ trách trước khi ngừng hoạt động.");
            });
        }
        account.updateStaffProfile(request.fullName().trim(), clean(request.phone()), request.status());
        return view(account);
    }
    @Transactional
    public void password(long id, StaffRequests.Password request) {
        staff(id).changePassword(encode(request.password()));
    }
    private String encode(String password) {
        if (password.getBytes(java.nio.charset.StandardCharsets.UTF_8).length > 72)
            throw new BadRequestException("Password must not exceed 72 UTF-8 bytes");
        return passwords.encode(password);
    }
    private User staff(long id) {
        return users.findById(id).filter(u -> STAFF.contains(u.getRole().getCode()))
                .orElseThrow(() -> new NotFoundException("Staff account not found"));
    }
    private static String clean(String value) { return value == null || value.isBlank() ? null : value.trim(); }
    private static UserResponse view(User user) {
        return new UserResponse(user.getId(), user.getFullName(), user.getEmail(), user.getPhone(),
                user.getRole().getCode(), user.getStatus().name());
    }
}
