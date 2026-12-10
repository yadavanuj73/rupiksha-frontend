package com.rupiksha.backend.service.impl;

import com.rupiksha.backend.api.dto.PgWalletDtos;
import com.rupiksha.backend.api.dto.WalletDtos;
import com.rupiksha.backend.domain.*;
import com.rupiksha.backend.repository.*;
import com.rupiksha.backend.service.PgWalletService;
import com.rupiksha.backend.service.WalletService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class CompositeWalletServiceImplTest {

    @Mock private WalletRepository walletRepository;
    @Mock private PgWalletRepository pgWalletRepository;
    @Mock private PgWalletEntryRepository pgWalletEntryRepository;
    @Mock private WalletSplitAllocationRepository splitAllocationRepository;
    @Mock private UserRepository userRepository;
    @Mock private WalletService walletService;
    @Mock private PgWalletService pgWalletService;

    @InjectMocks
    private CompositeWalletServiceImpl compositeWalletService;

    private UUID userId;
    private User user;
    private Wallet mainWallet;
    private PgWallet pgWallet;

    @BeforeEach
    void setUp() {
        userId = UUID.randomUUID();
        user = new User();
        user.setId(userId);
        user.setUsername("ret001");

        mainWallet = new Wallet();
        mainWallet.setId(UUID.randomUUID());
        mainWallet.setUser(user);
        mainWallet.setStatus(WalletStatus.ACTIVE);
        mainWallet.setLockedBalance(BigDecimal.ZERO);

        pgWallet = new PgWallet();
        pgWallet.setId(UUID.randomUUID());
        pgWallet.setUser(user);
        pgWallet.setStatus(WalletStatus.ACTIVE);
        pgWallet.setLockedBalance(BigDecimal.ZERO);
    }

    private void setupBalances(String mainBal, String pgBal) {
        mainWallet.setBalance(new BigDecimal(mainBal));
        pgWallet.setBalance(new BigDecimal(pgBal));
        when(splitAllocationRepository.findByBusinessTxnRef(anyString())).thenReturn(Optional.empty());
        when(walletRepository.findByUserIdWithLock(userId)).thenReturn(Optional.of(mainWallet));
        when(pgWalletService.getOrCreatePgWalletWithLock(userId)).thenReturn(pgWallet);
    }

    private void mockDebitResponses(String mainAfter, String pgAfter) {
        lenient().when(walletService.debitForService(eq(userId), any(), anyString(), any(), anyString(), anyString(), anyString()))
                .thenReturn(new WalletDtos.WalletBalanceResponse(
                        userId.toString(), "Ret", "ret001", "9999999999", "RETAILER",
                        new BigDecimal(mainAfter), BigDecimal.ZERO, new BigDecimal(mainAfter), BigDecimal.ZERO, "ACTIVE"
                ));
        lenient().when(pgWalletService.debitForEligibleService(eq(userId), any(), anyString(), anyString(), anyString(), anyString()))
                .thenAnswer(inv -> {
                    PgWalletEntry e = new PgWalletEntry();
                    e.setReferenceId("PGD-TEST-1");
                    e.setClosingBalance(new BigDecimal(pgAfter));
                    return e;
                });
    }

    @Test
    @DisplayName("Example 1: Main ₹100 + PG ₹10 for Txn ₹110 -> Main ₹100, PG ₹10 debited")
    void testExactCombinedMatch() {
        setupBalances("100.00", "10.00");
        mockDebitResponses("0.00", "0.00");

        PgWalletDtos.CombinedDebitResult res = compositeWalletService.debitEligibleService(
                userId, new BigDecimal("110.00"), "Recharge", WalletTransactionContext.RECHARGE, "RECHARGE", "TXN-1", "127.0.0.1", "TXN-1");

        assertEquals(new BigDecimal("100.00"), res.mainWalletDebited());
        assertEquals(new BigDecimal("10.00"), res.pgWalletDebited());
        verify(walletService).debitForService(eq(userId), eq(new BigDecimal("100.00")), anyString(), any(), anyString(), anyString(), eq("TXN-1-MAIN"));
        verify(pgWalletService).debitForEligibleService(eq(userId), eq(new BigDecimal("10.00")), anyString(), eq("TXN-1"), eq("TXN-1-PG"), anyString());
    }

    @Test
    @DisplayName("Example 2: Main ₹500 + PG ₹200 for Txn ₹100 -> Main ₹100, PG ₹0 debited")
    void testMainWalletCoversFullTransaction() {
        setupBalances("500.00", "200.00");
        mockDebitResponses("400.00", "200.00");

        PgWalletDtos.CombinedDebitResult res = compositeWalletService.debitEligibleService(
                userId, new BigDecimal("100.00"), "BBPS", WalletTransactionContext.BBPS_PAYMENT, "BBPS", "TXN-2", "127.0.0.1", "TXN-2");

        assertEquals(new BigDecimal("100.00"), res.mainWalletDebited());
        assertEquals(BigDecimal.ZERO.setScale(2), res.pgWalletDebited());
        verify(walletService).debitForService(eq(userId), eq(new BigDecimal("100.00")), anyString(), any(), anyString(), anyString(), eq("TXN-2-MAIN"));
        verify(pgWalletService, never()).debitForEligibleService(any(), any(), anyString(), anyString(), anyString(), anyString());
    }

    @Test
    @DisplayName("Example 3: Main ₹70 + PG ₹50 for Txn ₹100 -> Main ₹70, PG ₹30 debited")
    void testMainPartiallyCoversRemainderFromPg() {
        setupBalances("70.00", "50.00");
        mockDebitResponses("0.00", "20.00");

        PgWalletDtos.CombinedDebitResult res = compositeWalletService.debitEligibleService(
                userId, new BigDecimal("100.00"), "BBPS", WalletTransactionContext.BBPS_PAYMENT, "BBPS", "TXN-3", "127.0.0.1", "TXN-3");

        assertEquals(new BigDecimal("70.00"), res.mainWalletDebited());
        assertEquals(new BigDecimal("30.00"), res.pgWalletDebited());
    }

    @Test
    @DisplayName("Example 4: Main ₹40 + PG ₹20 for Txn ₹100 -> Rejected with no partial deduction")
    void testInsufficientCombinedBalanceRejected() {
        setupBalances("40.00", "20.00");

        IllegalArgumentException ex = assertThrows(IllegalArgumentException.class, () ->
                compositeWalletService.debitEligibleService(
                        userId, new BigDecimal("100.00"), "BBPS", WalletTransactionContext.BBPS_PAYMENT, "BBPS", "TXN-4", "127.0.0.1", "TXN-4"));

        assertTrue(ex.getMessage().contains("Insufficient wallet balance"));
        verify(walletService, never()).debitForService(any(), any(), anyString(), any(), anyString(), anyString(), anyString());
        verify(pgWalletService, never()).debitForEligibleService(any(), any(), anyString(), anyString(), anyString(), anyString());
        verify(splitAllocationRepository, never()).save(any());
    }

    @Test
    @DisplayName("Main ₹0 + PG ₹100 for Txn ₹75.55 -> Main ₹0, PG ₹75.55 debited")
    void testMainZeroPgSufficientWithDecimals() {
        setupBalances("0.00", "100.00");
        mockDebitResponses("0.00", "24.45");

        PgWalletDtos.CombinedDebitResult res = compositeWalletService.debitEligibleService(
                userId, new BigDecimal("75.55"), "Recharge", WalletTransactionContext.RECHARGE, "RECHARGE", "TXN-5", "127.0.0.1", "TXN-5");

        assertEquals(BigDecimal.ZERO.setScale(2), res.mainWalletDebited());
        assertEquals(new BigDecimal("75.55"), res.pgWalletDebited());
        verify(walletService, never()).debitForService(any(), any(), anyString(), any(), anyString(), anyString(), anyString());
        verify(pgWalletService).debitForEligibleService(eq(userId), eq(new BigDecimal("75.55")), anyString(), eq("TXN-5"), eq("TXN-5-PG"), anyString());
    }

    @Test
    @DisplayName("Idempotent replay returns existing split without double debit")
    void testIdempotentDebitReplay() {
        WalletSplitAllocation existing = new WalletSplitAllocation();
        existing.setBusinessTxnRef("TXN-IDEM");
        existing.setTotalAmount(new BigDecimal("110.00"));
        existing.setMainWalletDebited(new BigDecimal("100.00"));
        existing.setPgWalletDebited(new BigDecimal("10.00"));

        when(splitAllocationRepository.findByBusinessTxnRef("TXN-IDEM")).thenReturn(Optional.of(existing));
        when(walletRepository.findByUserId(userId)).thenReturn(Optional.of(mainWallet));
        when(pgWalletRepository.findByUserId(userId)).thenReturn(Optional.of(pgWallet));

        PgWalletDtos.CombinedDebitResult res = compositeWalletService.debitEligibleService(
                userId, new BigDecimal("110.00"), "Recharge", WalletTransactionContext.RECHARGE, "RECHARGE", "TXN-IDEM", "127.0.0.1", "TXN-IDEM");

        assertEquals(new BigDecimal("100.00"), res.mainWalletDebited());
        assertEquals(new BigDecimal("10.00"), res.pgWalletDebited());
        verify(walletService, never()).debitForService(any(), any(), anyString(), any(), anyString(), anyString(), anyString());
        verify(pgWalletService, never()).debitForEligibleService(any(), any(), anyString(), anyString(), anyString(), anyString());
    }

    @Test
    @DisplayName("Full refund of split txn returns ₹100 to Main and ₹50 to PG")
    void testFullSplitRefund() {
        WalletSplitAllocation alloc = new WalletSplitAllocation();
        alloc.setBusinessTxnRef("TXN-REF-1");
        alloc.setTotalAmount(new BigDecimal("150.00"));
        alloc.setMainWalletDebited(new BigDecimal("100.00"));
        alloc.setPgWalletDebited(new BigDecimal("50.00"));
        alloc.setMainWalletRefunded(BigDecimal.ZERO);
        alloc.setPgWalletRefunded(BigDecimal.ZERO);
        alloc.setPgWalletEntryRef("PGD-ORIG-1");

        PgWalletEntry origEntry = new PgWalletEntry();
        origEntry.setReferenceId("PGD-ORIG-1");

        when(splitAllocationRepository.findByBusinessTxnRefWithLock("TXN-REF-1")).thenReturn(Optional.of(alloc));
        when(pgWalletEntryRepository.findByReferenceId("PGD-ORIG-1")).thenReturn(Optional.of(origEntry));

        compositeWalletService.refundEligibleService(
                userId, new BigDecimal("150.00"), "Failed BBPS", "TXN-REF-1", WalletTransactionContext.REVERSAL, "BBPS", "127.0.0.1", "REF-1");

        verify(walletService).refundForService(eq(userId), eq(new BigDecimal("100.00")), anyString(), eq("TXN-REF-1"), any(), eq("BBPS"), anyString(), eq("REF-1-MAIN"));
        verify(pgWalletService).refundForEligibleService(eq(userId), eq(new BigDecimal("50.00")), anyString(), eq("TXN-REF-1"), eq(origEntry), eq("REF-1-PG"), anyString());
        assertEquals("FULLY_REFUNDED", alloc.getStatus());
    }

    @Test
    @DisplayName("Partial PG-only refund of ₹20 out of ₹50 PG debit credits ₹20 and blocks over-refund")
    void testPartialPgRefundAndOverRefundBlock() {
        WalletSplitAllocation alloc = new WalletSplitAllocation();
        alloc.setBusinessTxnRef("TXN-REF-2");
        alloc.setTotalAmount(new BigDecimal("150.00"));
        alloc.setMainWalletDebited(new BigDecimal("100.00"));
        alloc.setPgWalletDebited(new BigDecimal("50.00"));
        alloc.setMainWalletRefunded(BigDecimal.ZERO);
        alloc.setPgWalletRefunded(BigDecimal.ZERO);
        alloc.setPgWalletEntryRef("PGD-ORIG-2");

        when(splitAllocationRepository.findByBusinessTxnRefWithLock("TXN-REF-2")).thenReturn(Optional.of(alloc));

        compositeWalletService.refundEligibleServiceWithSplit(
                userId, BigDecimal.ZERO, new BigDecimal("20.00"), "Partial reversal", "TXN-REF-2",
                WalletTransactionContext.REVERSAL, "BBPS", "127.0.0.1", "REF-2");

        verify(walletService, never()).refundForService(any(), any(), anyString(), anyString(), any(), anyString(), anyString(), anyString());
        verify(pgWalletService).refundForEligibleService(eq(userId), eq(new BigDecimal("20.00")), anyString(), eq("TXN-REF-2"), any(), eq("REF-2-PG"), anyString());
        assertEquals("PARTIALLY_REFUNDED", alloc.getStatus());

        // Attempting to refund ₹40 more from PG (only ₹30 left) must fail!
        assertThrows(IllegalStateException.class, () ->
                compositeWalletService.refundEligibleServiceWithSplit(
                        userId, BigDecimal.ZERO, new BigDecimal("40.00"), "Over-refund", "TXN-REF-2",
                        WalletTransactionContext.REVERSAL, "BBPS", "127.0.0.1", "REF-3"));
    }
}
