package com.aquaflow.customer.application;

import com.aquaflow.auth.domain.User;
import com.aquaflow.auth.domain.UserStatus;
import com.aquaflow.auth.repository.UserRepository;
import com.aquaflow.customer.domain.Customer;
import com.aquaflow.customer.repository.CustomerRepository;
import com.aquaflow.shared.api.ConflictException;
import com.aquaflow.shared.api.NotFoundException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Chủ cửa hàng khóa/mở khóa tài khoản web của khách. Hồ sơ, đơn, công nợ và sổ vỏ không đổi; dùng được cả với hồ sơ
 * đã lưu trữ. Trả về false khi trạng thái không đổi, nhờ vậy nhật ký hoạt động không ghi thao tác thừa.
 */
@Service
public class CustomerAccountLockService {

    private final CustomerRepository customers;
    private final UserRepository users;

    public CustomerAccountLockService(CustomerRepository customers, UserRepository users) {
        this.customers = customers;
        this.users = users;
    }

    /** Khách bị đăng xuất ngay ở mọi thiết bị và không đăng nhập lại được. */
    @Transactional
    public boolean lockAccount(Long customerId) {
        return change(customerId, UserStatus.INACTIVE);
    }

    @Transactional
    public boolean unlockAccount(Long customerId) {
        return change(customerId, UserStatus.ACTIVE);
    }

    private boolean change(Long customerId, UserStatus status) {
        Customer customer = customers.findById(customerId)
                .orElseThrow(() -> new NotFoundException("Không tìm thấy khách hàng"));
        // Hồ sơ khách có thể gắn với tài khoản quản trị (quản trị viên từng đặt hàng): không khóa qua đường này.
        User account = customer.getUserId() == null ? null
                : users.findForUpdateById(customer.getUserId())
                        .filter(user -> "CUSTOMER".equalsIgnoreCase(user.getRole().getCode()))
                        .orElse(null);
        if (account == null) throw new ConflictException("Khách này chưa có tài khoản web.");
        if (account.getStatus() == status) return false;
        account.changeStatus(status);
        return true;
    }
}
