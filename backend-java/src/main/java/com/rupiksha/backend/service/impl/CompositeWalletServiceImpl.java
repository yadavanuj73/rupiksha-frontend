package com.rupiksha.backend.service.impl;

import com.rupiksha.backend.api.dto.PgWalletDtos;
import com.rupiksha.backend.api.dto.WalletDtos;
import com.rupiksha.backend.domain.*;
import com.rupiksha.backend.repository.*;
import com.rupiksha.backend.service.CompositeWalletService;
import com.rupiksha.backend.service.PgWalletService;
import com.rupiksha.backend.service.WalletService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Optional;
import java.util.UUID;

@Slf4j
@Service
@RequiredArgsConstructor
public class CompositeWalletServiceImpl implements CompositeWalletService {

    private final WalletRepository walletRepository;
    private final PgWalletRepository pgWalletRepository;
    private final PgWalletEntryRepository pgWalletEntryRepository;
    private final WalletSplitAllocationRepository splitAllocationRepository;
    private final UserRepository userRepository;
    private final WalletService walletService;
    private final PgWalletService pgWalletService;

    @Override
    @Transactional(readOnly = true)
    public BigDecimal getCombinedAvailableBalance(UUID userId) {
        BigDecimal mainAvail = walletRepository.findByUserId(userId)
                .map(w -> w.getBalance().subtract(w.getLockedBalance()).max(BigDecimal.ZERO))
                .orElse(BigDecimal.ZERO);
        BigDecimal pgAvail = pgWalletRepository.findByUserId(userId)
                .map(w -> w.getBalance().subtract(w.getLockedBalance()).max(BigDecimal.ZERO))
                .orElse(BigDecimal.ZERO);
        return mainAvail.add(pgAvail);
    }

    @Override
    @Transactional
    public PgWalletDtos.CombinedDebitResult debitEligibleService(
            UUID userId,
            BigDecimal rawAmount,
            String narration,
            WalletTransactionContext context,
            String serviceName,
            String businessTxnRef,
            String ipAddress,
            String idempotencyKey) {

        if (rawAmount == null || rawAmount.compareTo(BigDecimal.ZERO) <= 0) {
            throw new IllegalArgumentException("Debit amount must be positive");
        }
        if (businessTxnRef == null || businessTxnRef.isBlank()) {
            throw new IllegalArgumentException("Business transaction reference is required");
        }

        BigDecimal amount = rawAmount.setScale(2, RoundingMode.HALF_UP);

        // Idempotency check by businessTxnRef
        Optional<WalletSplitAllocation> existingOpt = splitAllocationRepository.findByBusinessTxnRef(businessTxnRef);
        if (existingOpt.isPresent()) {
            WalletSplitAllocation existing = existingOpt.get();
            BigDecimal mainBal = walletRepository.findByUserId(userId).map(Wallet::getBalance).orElse(BigDecimal.ZERO);
            BigDecimal pgBal = pgWalletRepository.findByUserId(userId).map(PgWallet::getBalance).orElse(BigDecimal.ZERO);
            return new PgWalletDtos.CombinedDebitResult(
                    existing.getBusinessTxnRef(),
                    existing.getTotalAmount(),
                    existing.getMainWalletDebited(),
                    existing.getPgWalletDebited(),
                    mainBal,
                    pgBal,
                    existing.getMainWalletEntryRef(),
                    existing.getPgWalletEntryRef()
            );
        }

        // Deterministic lock order: Main Wallet first, then PG Wallet
        Wallet mainWallet = walletRepository.findByUserIdWithLock(userId).orElseGet(() -> {
            User u = userRepository.findById(userId).orElseThrow(() -> new IllegalArgumentException("User not found"));
            Wallet w = new Wallet();
            w.setUser(u);
            w.setBalance(BigDecimal.ZERO);
            w.setLockedBalance(BigDecimal.ZERO);
            w.setStatus(WalletStatus.ACTIVE);
            return walletRepository.save(w);
        });

        PgWallet pgWallet = pgWalletService.getOrCreatePgWalletWithLock(userId);

        if (mainWallet.getStatus() == WalletStatus.FROZEN || mainWallet.getStatus() == WalletStatus.BLOCKED
                || mainWallet.getStatus() == WalletStatus.SUSPENDED) {
            throw new IllegalStateException("Main Wallet is not active for debits (" + mainWallet.getStatus() + ")");
        }

        BigDecimal mainAvail = mainWallet.getBalance().subtract(mainWallet.getLockedBalance()).max(BigDecimal.ZERO);
        BigDecimal pgAvail = (pgWallet.getStatus() == WalletStatus.ACTIVE)
                ? pgWallet.getBalance().subtract(pgWallet.getLockedBalance()).max(BigDecimal.ZERO)
                : BigDecimal.ZERO;

        BigDecimal combinedAvail = mainAvail.add(pgAvail);
        if (combinedAvail.compareTo(amount) < 0) {
            throw new IllegalArgumentException("Insufficient wallet balance. Available Main: ₹" + mainAvail
                    + ", PG: ₹" + pgAvail + ", Required: ₹" + amount);
        }

        // Priority 1: Main Wallet, Priority 2: PG Wallet
        BigDecimal mainDebit = amount.min(mainAvail).setScale(2, RoundingMode.HALF_UP);
        BigDecimal pgDebit = amount.subtract(mainDebit).setScale(2, RoundingMode.HALF_UP);

        String effectiveIdem = (idempotencyKey != null && !idempotencyKey.isBlank()) ? idempotencyKey : businessTxnRef;

        BigDecimal mainBalanceAfter = mainWallet.getBalance();
        String mainEntryRef = null;
        if (mainDebit.compareTo(BigDecimal.ZERO) > 0) {
            WalletDtos.WalletBalanceResponse mainRes = walletService.debitForService(
                    userId,
                    mainDebit,
                    narration,
                    context,
                    serviceName,
                    ipAddress,
                    effectiveIdem + "-MAIN"
            );
            mainBalanceAfter = mainRes.balance();
            mainEntryRef = effectiveIdem + "-MAIN";
        }

        BigDecimal pgBalanceAfter = pgWallet.getBalance();
        String pgEntryRef = null;
        if (pgDebit.compareTo(BigDecimal.ZERO) > 0) {
            PgWalletEntry pgEntry = pgWalletService.debitForEligibleService(
                    userId,
                    pgDebit,
                    serviceName + ": " + narration,
                    businessTxnRef,
                    effectiveIdem + "-PG",
                    ipAddress
            );
            pgBalanceAfter = pgEntry.getClosingBalance();
            pgEntryRef = pgEntry.getReferenceId();
        }

        WalletSplitAllocation allocation = new WalletSplitAllocation();
        allocation.setUser(mainWallet.getUser());
        allocation.setBusinessTxnRef(businessTxnRef);
        allocation.setServiceName(serviceName);
        allocation.setTransactionContext(context.name());
        allocation.setTotalAmount(amount);
        allocation.setMainWalletDebited(mainDebit);
        allocation.setPgWalletDebited(pgDebit);
        allocation.setMainWalletRefunded(BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP));
        allocation.setPgWalletRefunded(BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP));
        allocation.setMainWalletEntryRef(mainEntryRef);
        allocation.setPgWalletEntryRef(pgEntryRef);
        allocation.setStatus("DEBITED");
        splitAllocationRepository.save(allocation);

        log.info("Dual-wallet debit completed for user {} ref {}: Total ₹{} (Main ₹{}, PG ₹{})",
                userId, businessTxnRef, amount, mainDebit, pgDebit);

        return new PgWalletDtos.CombinedDebitResult(
                businessTxnRef,
                amount,
                mainDebit,
                pgDebit,
                mainBalanceAfter,
                pgBalanceAfter,
                mainEntryRef,
                pgEntryRef
        );
    }

    @Override
    @Transactional
    public void refundEligibleService(
            UUID userId,
            BigDecimal refundAmount,
            String narration,
            String businessTxnRef,
            WalletTransactionContext context,
            String serviceName,
            String ipAddress,
            String idempotencyKey) {

        if (refundAmount == null || refundAmount.compareTo(BigDecimal.ZERO) <= 0) {
            throw new IllegalArgumentException("Refund amount must be positive");
        }
        BigDecimal normalizedRefund = refundAmount.setScale(2, RoundingMode.HALF_UP);

        Optional<WalletSplitAllocation> allocOpt = splitAllocationRepository.findByBusinessTxnRefWithLock(businessTxnRef);
        if (allocOpt.isEmpty()) {
            // Legacy transaction funded solely by Main Wallet
            walletService.refundForService(userId, normalizedRefund, narration, businessTxnRef, context, serviceName, ipAddress, idempotencyKey);
            return;
        }

        WalletSplitAllocation alloc = allocOpt.get();
        BigDecimal remMain = alloc.getMainWalletDebited().subtract(alloc.getMainWalletRefunded());
        BigDecimal remPg = alloc.getPgWalletDebited().subtract(alloc.getPgWalletRefunded());
        BigDecimal remTotal = remMain.add(remPg);

        if (normalizedRefund.compareTo(remTotal) > 0) {
            throw new IllegalStateException("Refund amount ₹" + normalizedRefund
                    + " exceeds remaining refundable amount ₹" + remTotal + " for ref " + businessTxnRef);
        }

        BigDecimal pgRefund;
        BigDecimal mainRefund;
        if (normalizedRefund.compareTo(remTotal) == 0) {
            pgRefund = remPg;
            mainRefund = remMain;
        } else {
            pgRefund = normalizedRefund.min(remPg);
            mainRefund = normalizedRefund.subtract(pgRefund);
        }

        executeSplitRefund(alloc, userId, mainRefund, pgRefund, narration, businessTxnRef, context, serviceName, ipAddress, idempotencyKey);
    }

    @Override
    @Transactional
    public void refundEligibleServiceWithSplit(
            UUID userId,
            BigDecimal mainRefundRequested,
            BigDecimal pgRefundRequested,
            String narration,
            String businessTxnRef,
            WalletTransactionContext context,
            String serviceName,
            String ipAddress,
            String idempotencyKey) {

        BigDecimal reqMain = mainRefundRequested != null ? mainRefundRequested.setScale(2, RoundingMode.HALF_UP) : BigDecimal.ZERO;
        BigDecimal reqPg = pgRefundRequested != null ? pgRefundRequested.setScale(2, RoundingMode.HALF_UP) : BigDecimal.ZERO;

        if (reqMain.compareTo(BigDecimal.ZERO) < 0 || reqPg.compareTo(BigDecimal.ZERO) < 0
                || reqMain.add(reqPg).compareTo(BigDecimal.ZERO) <= 0) {
            throw new IllegalArgumentException("Refund amounts must be non-negative and total > 0");
        }

        WalletSplitAllocation alloc = splitAllocationRepository.findByBusinessTxnRefWithLock(businessTxnRef)
                .orElseThrow(() -> new IllegalArgumentException("No split allocation found for ref: " + businessTxnRef));

        BigDecimal remMain = alloc.getMainWalletDebited().subtract(alloc.getMainWalletRefunded());
        BigDecimal remPg = alloc.getPgWalletDebited().subtract(alloc.getPgWalletRefunded());

        if (reqMain.compareTo(remMain) > 0) {
            throw new IllegalStateException("Requested Main Wallet refund ₹" + reqMain + " exceeds remaining ₹" + remMain);
        }
        if (reqPg.compareTo(remPg) > 0) {
            throw new IllegalStateException("Requested PG Wallet refund ₹" + reqPg + " exceeds remaining ₹" + remPg);
        }

        executeSplitRefund(alloc, userId, reqMain, reqPg, narration, businessTxnRef, context, serviceName, ipAddress, idempotencyKey);
    }

    private void executeSplitRefund(
            WalletSplitAllocation alloc,
            UUID userId,
            BigDecimal mainRefund,
            BigDecimal pgRefund,
            String narration,
            String businessTxnRef,
            WalletTransactionContext context,
            String serviceName,
            String ipAddress,
            String idempotencyKey) {

        String effectiveIdem = (idempotencyKey != null && !idempotencyKey.isBlank())
                ? idempotencyKey
                : "REF-" + businessTxnRef;

        if (mainRefund.compareTo(BigDecimal.ZERO) > 0) {
            walletService.refundForService(
                    userId,
                    mainRefund,
                    narration,
                    businessTxnRef,
                    context,
                    serviceName,
                    ipAddress,
                    effectiveIdem + "-MAIN"
            );
            alloc.setMainWalletRefunded(alloc.getMainWalletRefunded().add(mainRefund));
        }

        if (pgRefund.compareTo(BigDecimal.ZERO) > 0) {
            PgWalletEntry origEntry = alloc.getPgWalletEntryRef() != null
                    ? pgWalletEntryRepository.findByReferenceId(alloc.getPgWalletEntryRef()).orElse(null)
                    : null;
            pgWalletService.refundForEligibleService(
                    userId,
                    pgRefund,
                    "Refund (" + serviceName + "): " + narration,
                    businessTxnRef,
                    origEntry,
                    effectiveIdem + "-PG",
                    ipAddress
            );
            alloc.setPgWalletRefunded(alloc.getPgWalletRefunded().add(pgRefund));
        }

        BigDecimal remTotal = alloc.getMainWalletDebited().subtract(alloc.getMainWalletRefunded())
                .add(alloc.getPgWalletDebited().subtract(alloc.getPgWalletRefunded()));
        alloc.setStatus(remTotal.compareTo(BigDecimal.ZERO) == 0 ? "FULLY_REFUNDED" : "PARTIALLY_REFUNDED");
        splitAllocationRepository.save(alloc);

        log.info("Source-aware split refund completed for user {} ref {}: Main ₹{}, PG ₹{}",
                userId, businessTxnRef, mainRefund, pgRefund);
    }
}
