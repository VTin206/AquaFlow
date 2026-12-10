package com.aquaflow.auth.repository;

import com.aquaflow.auth.domain.User;
import com.aquaflow.auth.domain.UserStatus;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

public interface UserRepository extends JpaRepository<User, Long> {
    @EntityGraph(attributePaths = "role")
    java.util.List<User> findByRoleCodeInOrderByIdDesc(java.util.Collection<String> codes);

    @EntityGraph(attributePaths = "role")
    Optional<User> findByEmailIgnoreCase(String email);

    @EntityGraph(attributePaths = "role")
    Optional<User> findByGoogleSubject(String googleSubject);

    @EntityGraph(attributePaths = "role")
    Optional<User> findByIdAndStatus(Long id, UserStatus status);

    /** Khóa dòng người dùng, cùng khóa mà luồng xếp tài xế vào chuyến dùng, để hai thao tác không chạy chéo nhau. */
    @EntityGraph(attributePaths = "role")
    @org.springframework.data.jpa.repository.Lock(jakarta.persistence.LockModeType.PESSIMISTIC_WRITE)
    @org.springframework.data.jpa.repository.Query("select u from User u where u.id = :id")
    Optional<User> findForUpdateById(@org.springframework.data.repository.query.Param("id") Long id);

    /**
     * Chuyến chưa chốt (chờ xuất phát hoặc đang giao) mà người này phụ trách. Người phụ trách là tài xế của chuyến,
     * chuyến cũ không có tài xế thì là người tạo chuyến, giống điều kiện khi chốt chuyến.
     */
    @org.springframework.data.jpa.repository.Query(value = """
            SELECT t.id FROM delivery_trips t
            WHERE COALESCE(t.driver_id, t.created_by) = :userId AND t.status IN ('CREATED', 'IN_PROGRESS')
            ORDER BY t.id LIMIT 1
            """, nativeQuery = true)
    Optional<Long> openTripOf(@org.springframework.data.repository.query.Param("userId") long userId);
}
