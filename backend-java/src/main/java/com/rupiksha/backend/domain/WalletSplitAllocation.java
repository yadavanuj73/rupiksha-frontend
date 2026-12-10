package com.rupiksha.backend.domain;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

@Getter
@Setter
@Entity
@Table(name = "wallet_split_allocations")
public class WalletSplitAllocation {
    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @ManyToOne(optional = false, fetch = FetchType.LAZY)
    @JoinColumn(name = "user_id", nullable = false)
    private User user;

    @Column(name = "business_txn_ref", nullable = false, unique = true, length = 128)
    private String businessTxnRef;

    @Column(name = "service_name", nullable = false, length = 50)
    private String serviceName;

    @Column(name = "transaction_context", nullable = false, length = 50)
    private String transactionContext;

    @Column(name = "total_amount", nullable = false, precision = 18, scale = 2)
    private BigDecimal totalAmount;

    @Column(name = "main_wallet_debited", nullable = false, precision = 18, scale = 2)
    private BigDecimal mainWalletDebited = BigDecimal.ZERO;

    @Column(name = "pg_wallet_debited", nullable = false, precision = 18, scale = 2)
    private BigDecimal pgWalletDebited = BigDecimal.ZERO;

    @Column(name = "main_wallet_refunded", nullable = false, precision = 18, scale = 2)
    private BigDecimal mainWalletRefunded = BigDecimal.ZERO;

    @Column(name = "pg_wallet_refunded", nullable = false, precision = 18, scale = 2)
    private BigDecimal pgWalletRefunded = BigDecimal.ZERO;

    @Column(name = "main_wallet_entry_ref", length = 64)
    private String mainWalletEntryRef;

    @Column(name = "pg_wallet_entry_ref", length = 64)
    private String pgWalletEntryRef;

    @Column(nullable = false, length = 30)
    private String status = "DEBITED"; // DEBITED, PARTIALLY_REFUNDED, FULLY_REFUNDED

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt = Instant.now();

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt = Instant.now();

    @PreUpdate
    public void onUpdate() {
        this.updatedAt = Instant.now();
    }
}
