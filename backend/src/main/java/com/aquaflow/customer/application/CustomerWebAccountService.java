package com.aquaflow.customer.application;

import com.aquaflow.auth.domain.User;
import com.aquaflow.auth.domain.UserStatus;
import com.aquaflow.auth.repository.UserRepository;
import com.aquaflow.customer.domain.Customer;
import com.aquaflow.customer.repository.CustomerRepository;
import com.aquaflow.shared.api.ConflictException;
import com.aquaflow.shared.api.NotFoundException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Chủ cửa hàng khóa, mở khóa hoặc xóa hẳn tài khoản web của khách; dùng được cả với hồ sơ đã lưu trữ.
 * Khóa không đổi hồ sơ, đơn, công nợ và sổ vỏ.
 */
@Service
public class CustomerWebAccountService {

    private static final String HAS_HISTORY =
            "Khách đã có đơn hàng, sổ vỏ, tiền cọc hoặc tin nhắn đặt hàng nên không xóa được. Hãy khóa tài khoản hoặc lưu trữ hồ sơ.";

    private final CustomerRepository customers;
    private final UserRepository users;

    public CustomerWebAccountService(CustomerRepository customers, UserRepository users) {
        this.customers = customers;
        this.users = users;
    }

    /**
     * Khách bị đăng xuất ngay ở mọi thiết bị và không đăng nhập lại được.
     * Trả về false khi trạng thái không đổi, nhờ vậy nhật ký hoạt động không ghi thao tác thừa.
     */
    @Transactional
    public boolean lockAccount(Long customerId) {
        return change(customerId, UserStatus.INACTIVE);
    }

    @Transactional
    public boolean unlockAccount(Long customerId) {
        return change(customerId, UserStatus.ACTIVE);
    }

    /**
     * Xóa hẳn tài khoản cùng hồ sơ và địa chỉ của khách chưa phát sinh gì, không khôi phục được.
     * Đơn đã hủy vẫn tính là đã phát sinh. Dữ liệu ghi xen vào lúc đang xóa bị khóa ngoại chặn, cả thao tác được hoàn lại.
     */
    @Transactional
    public void deleteAccount(Long customerId) {
        Customer customer = customer(customerId);
        User account = webAccount(customer);
        if (customers.hasHistory(customerId)) throw new ConflictException(HAS_HISTORY);
        try {
            customers.deleteAddresses(customerId);
            // Giữ các dòng nhật ký do chính khách tạo (thêm, sửa địa chỉ), chỉ bỏ liên kết tới tài khoản bị xóa.
            customers.detachActivityLog(account.getId());
            customers.delete(customer);
            customers.flush();
            users.delete(account);
            users.flush();
        } catch (DataIntegrityViolationException e) {
            throw new ConflictException(HAS_HISTORY);
        }
    }

    private boolean change(Long customerId, UserStatus status) {
        User account = webAccount(customer(customerId));
        if (account.getStatus() == status) return false;
        account.changeStatus(status);
        return true;
    }

    private Customer customer(Long customerId) {
        return customers.findById(customerId)
                .orElseThrow(() -> new NotFoundException("Không tìm thấy khách hàng"));
    }

    private User webAccount(Customer customer) {
        // Hồ sơ khách có thể gắn với tài khoản quản trị (quản trị viên từng đặt hàng): không khóa hay xóa qua đường này.
        User account = customer.getUserId() == null ? null
                : users.findForUpdateById(customer.getUserId())
                        .filter(user -> "CUSTOMER".equalsIgnoreCase(user.getRole().getCode()))
                        .orElse(null);
        if (account == null) throw new ConflictException("Khách này chưa có tài khoản web.");
        return account;
    }
}
