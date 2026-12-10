package com.rupiksha.backend.api.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Map;

public class PgWalletDtos {

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record PgWalletBalanceResponse(
            String userId,
            String username,
            String fullName,
            String role,
            BigDecimal pgBalance,
            BigDecimal pgLockedBalance,
            BigDecimal pgAvailableBalance,
            String pgStatus,
            BigDecimal mainAvailableBalance,
            BigDecimal combinedAvailableBalance,
            boolean withdrawable,
            boolean transferable,
            Instant updatedAt
    ) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record CreateAddMoneyOrderRequest(
            @NotNull(message = "Amount is required")
            @DecimalMin(value = "1.00", message = "Minimum add money amount is ₹1.00")
            @DecimalMax(value = "500000.00", message = "Maximum add money amount per transaction is ₹5,00,000.00")
            BigDecimal amount
    ) {}

    public record CreateAddMoneyOrderResponse(
            boolean success,
            String orderId,
            String internalRef,
            String razorpayKeyId,
            BigDecimal amount,
            String currency,
            String status,
            String fullName,
            String mobile,
            String email,
            String message
    ) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record VerifyAddMoneyRequest(
            @NotBlank(message = "Razorpay order ID is required") String razorpayOrderId,
            @NotBlank(message = "Razorpay payment ID is required") String razorpayPaymentId,
            @NotBlank(message = "Razorpay signature is required") String razorpaySignature
    ) {}

    public record VerifyAddMoneyResponse(
            boolean success,
            String message,
            String status,
            String orderId,
            String paymentId,
            BigDecimal creditedAmount,
            BigDecimal pgBalance,
            String referenceId
    ) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record CancelAddMoneyOrderRequest(
            @NotBlank(message = "Razorpay order ID is required") String razorpayOrderId,
            String reason
    ) {}

    public record PgWalletHistoryEntryResponse(
            String id,
            String referenceId,
            String entryType,
            String transactionSource,
            BigDecimal amount,
            BigDecimal openingBalance,
            BigDecimal closingBalance,
            String status,
            String description,
            String linkedBusinessTxnRef,
            String razorpayOrderId,
            String razorpayPaymentId,
            BigDecimal mainWalletPortion,
            BigDecimal pgWalletPortion,
            Instant createdAt
    ) {}

    public record AdminPgWalletSummaryResponse(
            String walletId,
            String userId,
            String username,
            String fullName,
            String mobile,
            String role,
            BigDecimal balance,
            BigDecimal lockedBalance,
            String status,
            Instant updatedAt
    ) {}

    public record CombinedDebitResult(
            String businessTxnRef,
            BigDecimal totalAmount,
            BigDecimal mainWalletDebited,
            BigDecimal pgWalletDebited,
            BigDecimal mainBalanceAfter,
            BigDecimal pgBalanceAfter,
            String mainEntryRef,
            String pgEntryRef
    ) {}
}
