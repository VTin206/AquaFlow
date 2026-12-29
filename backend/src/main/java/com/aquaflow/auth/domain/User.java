package com.aquaflow.auth.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;

import java.time.Instant;

@Entity
@Table(name = "users")
public class User {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "role_id", nullable = false)
    private Role role;

    @Column(name = "full_name", nullable = false, length = 150)
    private String fullName;

    @Column(unique = true, length = 150)
    private String email;

    @Column(length = 20)
    private String phone;

    @Column(name = "password_hash", nullable = false, columnDefinition = "TEXT")
    private String passwordHash;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private UserStatus status;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    /** Mã định danh tài khoản Google đã liên kết (claim "sub"); null nếu chưa đăng nhập bằng Google. */
    @Column(name = "google_subject", unique = true)
    private String googleSubject;

    @Column(name = "credentials_version", nullable = false)
    private int credentialsVersion;

    public int getCredentialsVersion() { return credentialsVersion; }

    public void updateStaffProfile(String fullName, String phone, UserStatus status) {
        this.fullName = fullName;
        this.phone = phone;
        changeStatus(status);
    }

    /** Khóa hoặc mở khóa; đổi trạng thái thì mọi phiên đăng nhập cũ hết hiệu lực, kể cả sau khi mở lại. */
    public void changeStatus(UserStatus status) {
        if (this.status != status) credentialsVersion++;
        this.status = status;
    }

    public void changePassword(String encodedPassword) {
        this.passwordHash = encodedPassword;
        credentialsVersion++;
    }

    public String getGoogleSubject() {
        return googleSubject;
    }

    /** Liên kết tài khoản Google (claim "sub"); lần sau đăng nhập Google tra theo mã này thay vì email. */
    public void linkGoogle(String subject) {
        this.googleSubject = subject;
    }

    public void updateCustomerProfile(String fullName, String phone) {
        this.fullName = fullName;
        this.phone = phone;
    }

    protected User() {
    }

    public User(Role role, String fullName, String email, String phone, String passwordHash, UserStatus status) {
        this.role = role;
        this.fullName = fullName;
        this.email = email;
        this.phone = phone;
        this.passwordHash = passwordHash;
        this.status = status;
        this.createdAt = Instant.now();
    }

    public Long getId() {
        return id;
    }

    public Role getRole() {
        return role;
    }

    public String getFullName() {
        return fullName;
    }

    public String getEmail() {
        return email;
    }

    public String getPhone() {
        return phone;
    }

    public String getPasswordHash() {
        return passwordHash;
    }

    public UserStatus getStatus() {
        return status;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public boolean isActive() {
        return status == UserStatus.ACTIVE;
    }
}
