package com.aquaflow.messageorder.domain;

import jakarta.persistence.*;

import java.time.OffsetDateTime;

@Entity
@Table(
        name = "customer_channels",
        uniqueConstraints =
                @UniqueConstraint(
                        name = "uq_customer_channels_identity",
                        columnNames = {"channel", "external_user_id"}))
public class CustomerChannel {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, length = 20)
    private String channel = "ZALO";

    @Column(name = "external_user_id", nullable = false, length = 200)
    private String externalUserId;

    @Column(name = "customer_id")
    private Long customerId;

    @Column(name = "verified_phone", length = 20)
    private String verifiedPhone;

    @Column(name = "phone_verified_at")
    private OffsetDateTime phoneVerifiedAt;

    @Column(name = "pending_phone", length = 20)
    private String pendingPhone;

    @Column(name = "verification_id", length = 64)
    private String verificationId;

    @Column(name = "verification_expires_at")
    private OffsetDateTime verificationExpiresAt;

    @Column(name = "verification_attempts", nullable = false)
    private int verificationAttempts;

    @Column(name = "created_at", nullable = false)
    private OffsetDateTime createdAt = OffsetDateTime.now();

    protected CustomerChannel() {}

    public CustomerChannel(String externalUserId) {
        this.externalUserId = externalUserId;
    }

    public void verifyPhone(String phone) {
        this.verifiedPhone = phone;
        this.phoneVerifiedAt = OffsetDateTime.now();
        pendingPhone = null;
        verificationId = null;
        verificationExpiresAt = null;
    }

    public void startVerification(String phone, String id, OffsetDateTime expiresAt) {
        pendingPhone = phone;
        verificationId = id;
        verificationExpiresAt = expiresAt;
        verificationAttempts = 0;
    }

    public String takeVerificationAttempt(String phone, OffsetDateTime now) {
        if (!phone.equals(pendingPhone)
                || verificationExpiresAt == null
                || !verificationExpiresAt.isAfter(now)
                || verificationAttempts >= 5) return null;
        verificationAttempts++;
        return verificationId;
    }

    public void linkCustomer(Long id) {
        this.customerId = id;
    }

    public String getExternalUserId() {
        return externalUserId;
    }

    public Long getCustomerId() {
        return customerId;
    }

    public String getVerifiedPhone() {
        return verifiedPhone;
    }

    public boolean hasVerifiedPhone() {
        return phoneVerifiedAt != null;
    }
}
