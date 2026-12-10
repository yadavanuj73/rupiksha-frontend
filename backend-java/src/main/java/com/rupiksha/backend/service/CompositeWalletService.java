package com.rupiksha.backend.service;

import com.rupiksha.backend.api.dto.PgWalletDtos;
import com.rupiksha.backend.domain.WalletTransactionContext;

import java.math.BigDecimal;
import java.util.UUID;

public interface CompositeWalletService {

    BigDecimal getCombinedAvailableBalance(UUID userId);

    PgWalletDtos.CombinedDebitResult debitEligibleService(
            UUID userId,
            BigDecimal amount,
            String narration,
            WalletTransactionContext context,
            String serviceName,
            String businessTxnRef,
            String ipAddress,
            String idempotencyKey
    );

    void refundEligibleService(
            UUID userId,
            BigDecimal refundAmount,
            String narration,
            String businessTxnRef,
            WalletTransactionContext context,
            String serviceName,
            String ipAddress,
            String idempotencyKey
    );

    void refundEligibleServiceWithSplit(
            UUID userId,
            BigDecimal mainRefundRequested,
            BigDecimal pgRefundRequested,
            String narration,
            String businessTxnRef,
            WalletTransactionContext context,
            String serviceName,
            String ipAddress,
            String idempotencyKey
    );
}
