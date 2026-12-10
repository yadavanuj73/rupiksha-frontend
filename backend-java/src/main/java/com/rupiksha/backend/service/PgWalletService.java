package com.rupiksha.backend.service;

import com.rupiksha.backend.api.dto.PgWalletDtos;
import com.rupiksha.backend.domain.PgWallet;
import com.rupiksha.backend.domain.PgWalletEntry;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.UUID;

public interface PgWalletService {

    PgWalletDtos.PgWalletBalanceResponse getBalance(UUID userId);

    PgWalletDtos.CreateAddMoneyOrderResponse createAddMoneyOrder(UUID userId, BigDecimal amount, String ipAddress);

    PgWalletDtos.VerifyAddMoneyResponse verifyAddMoneyPayment(
            UUID userId,
            PgWalletDtos.VerifyAddMoneyRequest request,
            String ipAddress
    );

    void cancelAddMoneyOrder(UUID userId, String razorpayOrderId, String reason);

    void handleRazorpayWebhook(String rawPayload, Map<String, String> headers, String ipAddress);

    Page<PgWalletDtos.PgWalletHistoryEntryResponse> getHistory(
            UUID userId,
            String entryType,
            String source,
            String status,
            String search,
            String startDate,
            String endDate,
            Pageable pageable
    );

    List<PgWalletDtos.AdminPgWalletSummaryResponse> getAdminWalletsList();

    Page<PgWalletDtos.PgWalletHistoryEntryResponse> getAdminHistory(
            UUID userId,
            String entryType,
            String source,
            String status,
            String search,
            String startDate,
            String endDate,
            Pageable pageable
    );

    /**
     * Internal service-only methods used by CompositeWalletService.
     * Never expose generic credit/debit endpoints for PG Wallet.
     */
    PgWallet getOrCreatePgWalletWithLock(UUID userId);

    PgWalletEntry debitForEligibleService(
            UUID userId,
            BigDecimal amount,
            String description,
            String businessTxnRef,
            String idempotencyKey,
            String ipAddress
    );

    PgWalletEntry refundForEligibleService(
            UUID userId,
            BigDecimal amount,
            String description,
            String businessTxnRef,
            PgWalletEntry originalDebitEntry,
            String idempotencyKey,
            String ipAddress
    );
}
