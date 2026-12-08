package com.rupiksha.aeps.provider.fingpay.entity;

import jakarta.persistence.*;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.UUID;

@Entity
@Table(name = "fingpay_cw_otp_requests")
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class FingpayCwOtpRequest {

    public enum Status {
        INITIATED,
        GENERATED,
        ONUS_NOT_REQUIRED,
        CONSUMED,
        FAILED,
        UNCERTAIN,
        EXPIRED,
        INVALIDATED
    }

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "user_id", nullable = false)
    private UUID userId;

    @Column(name = "merchant_txn_id", nullable = false, unique = true, length = 64)
    private String merchantTxnId;

    @Column(name = "fp_transaction_id", unique = true, length = 100)
    private String fpTransactionId;

    @Column(name = "service_type", nullable = false, length = 32)
    @Builder.Default
    private String serviceType = "CASH_WITHDRAWAL";

    @Column(name = "provider", nullable = false, length = 32)
    @Builder.Default
    private String provider = "fingpay";

    @Column(name = "amount", nullable = false, precision = 12, scale = 2)
    private BigDecimal amount;

    @Column(name = "customer_id_hash", nullable = false, length = 64)
    private String customerIdHash;

    @Column(name = "customer_id_masked", length = 24)
    private String customerIdMasked;

    @Column(name = "bank_iin", nullable = false, length = 24)
    private String bankIin;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 24)
    private Status status;

    @Column(name = "response_code", length = 32)
    private String responseCode;

    @Column(name = "response_message", length = 255)
    private String responseMessage;

    @Column(name = "expires_at", nullable = false)
    private LocalDateTime expiresAt;

    @Column(name = "consumed_at")
    private LocalDateTime consumedAt;

    @Column(name = "consumed_transaction_id", length = 64)
    private String consumedTransactionId;

    @Column(name = "created_at", nullable = false)
    private LocalDateTime createdAt;

    @Column(name = "updated_at", nullable = false)
    private LocalDateTime updatedAt;

    @PrePersist
    protected void onCreate() {
        LocalDateTime now = LocalDateTime.now();
        if (createdAt == null) createdAt = now;
        if (updatedAt == null) updatedAt = now;
    }

    @PreUpdate
    protected void onUpdate() {
        updatedAt = LocalDateTime.now();
    }
}
