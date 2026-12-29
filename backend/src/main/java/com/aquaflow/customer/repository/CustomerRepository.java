package com.aquaflow.customer.repository;

import com.aquaflow.customer.domain.Customer;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

public interface CustomerRepository extends JpaRepository<Customer, Long> {
    @org.springframework.data.jpa.repository.Lock(jakarta.persistence.LockModeType.PESSIMISTIC_WRITE)
    @org.springframework.data.jpa.repository.Query("select c from Customer c where c.id = :id and c.active = true")
    Optional<Customer> lockActiveById(@org.springframework.data.repository.query.Param("id") Long id);

    List<Customer> findAllByActiveTrue();

    Optional<Customer> findByIdAndActiveTrue(Long id);

    Optional<Customer> findByUserIdAndActiveTrue(Long userId);

    Optional<Customer> findByUserId(Long userId);

    Optional<Customer> findByPhoneAndActiveTrue(String phone);

    boolean existsByPhoneAndActiveTrue(String phone);

    boolean existsByPhoneAndActiveTrueAndIdNot(String phone, Long id);

    List<Customer> findAllByActiveFalseOrderByFullNameAscIdAsc();

    /** Khách đã phát sinh đơn (kể cả đơn hủy), vỏ, cọc hoặc tin nhắn đặt hàng: không được xóa hẳn. */
    @Query(nativeQuery = true, value = """
            SELECT EXISTS (SELECT 1 FROM orders WHERE customer_id = :id)
                OR EXISTS (SELECT 1 FROM bottle_transactions WHERE customer_id = :id)
                OR EXISTS (SELECT 1 FROM deposit_transactions WHERE customer_id = :id)
                OR EXISTS (SELECT 1 FROM bottle_ledger_requests WHERE customer_id = :id)
                OR EXISTS (SELECT 1 FROM delivery_bottle_manifests WHERE customer_id = :id)
                OR EXISTS (SELECT 1 FROM customer_channels WHERE customer_id = :id)
                OR EXISTS (SELECT 1 FROM order_drafts WHERE customer_id = :id)
                OR EXISTS (SELECT 1 FROM chat_messages WHERE customer_id = :id)
            """)
    boolean hasHistory(@Param("id") Long id);

    @Modifying
    @Query(nativeQuery = true, value = "DELETE FROM customer_addresses WHERE customer_id = :id")
    void deleteAddresses(@Param("id") Long id);

    @Modifying
    @Query(nativeQuery = true, value = "UPDATE audit_logs SET actor_id = NULL WHERE actor_id = :userId")
    void detachActivityLog(@Param("userId") Long userId);
}
