package com.rupiksha.backend.service.impl;

import com.rupiksha.backend.api.dto.PgWalletDtos;
import com.rupiksha.backend.config.AppProperties;
import com.rupiksha.backend.domain.*;
import com.rupiksha.backend.integration.payment.RazorpayPaymentGatewayProvider;
import com.rupiksha.backend.repository.*;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.core.env.Environment;
import org.springframework.security.access.AccessDeniedException;

import java.math.BigDecimal;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class PgWalletServiceImplTest {

    @Mock private PgWalletRepository pgWalletRepository;
    @Mock private PgWalletEntryRepository pgWalletEntryRepository;
    @Mock private PgWalletAddMoneyOrderRepository addMoneyOrderRepository;
    @Mock private WalletSplitAllocationRepository splitAllocationRepository;
    @Mock private WalletRepository walletRepository;
    @Mock private UserRepository userRepository;
    @Mock private RazorpayPaymentGatewayProvider razorpayPaymentGatewayProvider;
    @Mock private AppProperties appProperties;
    @Mock private Environment environment;

    @InjectMocks
    private PgWalletServiceImpl pgWalletService;

    private UUID userId;
    private User user;
    private PgWallet pgWallet;

    @BeforeEach
    void setUp() {
        userId = UUID.randomUUID();
        user = new User();
        user.setId(userId);
        user.setUsername("ret001");
        user.setFullName("Test Retailer");
        user.setMobile("9999999999");
        user.setEmail("ret@example.com");

        pgWallet = new PgWallet();
        pgWallet.setId(UUID.randomUUID());
        pgWallet.setUser(user);
        pgWallet.setBalance(new BigDecimal("100.00"));
        pgWallet.setLockedBalance(BigDecimal.ZERO);
        pgWallet.setStatus(WalletStatus.ACTIVE);

        lenient().when(environment.getActiveProfiles()).thenReturn(new String[]{"dev"});
        var paymentProps = new AppProperties.PaymentProvider("razorpay", "https://api.razorpay.com", "rzp_test_key", "rzp_test_secret", "webhook_secret");
        lenient().when(appProperties.providers()).thenReturn(new AppProperties.Providers(null, paymentProps));
    }

    @Test
    @DisplayName("Verify Add Money succeeds on valid signature and credits PG Wallet")
    void testVerifyAddMoneySuccess() {
        PgWalletAddMoneyOrder order = new PgWalletAddMoneyOrder();
        order.setUser(user);
        order.setRazorpayOrderId("order_real_123");
        order.setAmount(new BigDecimal("500.00"));
        order.setStatus(PgWalletOrderStatus.PENDING);

        when(addMoneyOrderRepository.findByRazorpayOrderIdWithLock("order_real_123")).thenReturn(Optional.of(order));
        when(addMoneyOrderRepository.existsByRazorpayPaymentId("pay_123")).thenReturn(false);
        when(razorpayPaymentGatewayProvider.verifyPaymentSignature(anyMap())).thenReturn(true);
        when(pgWalletEntryRepository.findByIdempotencyKey("PG-ADD-order_real_123")).thenReturn(Optional.empty());
        when(pgWalletRepository.findByUserIdWithLock(userId)).thenReturn(Optional.of(pgWallet));
        when(pgWalletEntryRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));

        PgWalletDtos.VerifyAddMoneyResponse res = pgWalletService.verifyAddMoneyPayment(
                userId,
                new PgWalletDtos.VerifyAddMoneyRequest("order_real_123", "pay_123", "valid_sig"),
                "127.0.0.1"
        );

        assertTrue(res.success());
        assertEquals(new BigDecimal("600.00"), res.pgBalance());
        assertEquals(PgWalletOrderStatus.SUCCESS, order.getStatus());
        verify(pgWalletRepository).save(pgWallet);
    }

    @Test
    @DisplayName("Cross-user verification attempt is rejected with AccessDeniedException")
    void testCrossUserVerificationRejected() {
        UUID otherUserId = UUID.randomUUID();
        PgWalletAddMoneyOrder order = new PgWalletAddMoneyOrder();
        order.setUser(user); // belongs to userId
        order.setRazorpayOrderId("order_real_123");
        order.setAmount(new BigDecimal("500.00"));
        order.setStatus(PgWalletOrderStatus.PENDING);

        when(addMoneyOrderRepository.findByRazorpayOrderIdWithLock("order_real_123")).thenReturn(Optional.of(order));

        assertThrows(AccessDeniedException.class, () ->
                pgWalletService.verifyAddMoneyPayment(
                        otherUserId,
                        new PgWalletDtos.VerifyAddMoneyRequest("order_real_123", "pay_123", "sig"),
                        "127.0.0.1"
                ));

        verify(pgWalletRepository, never()).save(any());
    }

    @Test
    @DisplayName("Invalid signature marks order FAILED and does not credit PG Wallet")
    void testInvalidSignatureRejected() {
        PgWalletAddMoneyOrder order = new PgWalletAddMoneyOrder();
        order.setUser(user);
        order.setRazorpayOrderId("order_real_123");
        order.setAmount(new BigDecimal("500.00"));
        order.setStatus(PgWalletOrderStatus.PENDING);

        when(addMoneyOrderRepository.findByRazorpayOrderIdWithLock("order_real_123")).thenReturn(Optional.of(order));
        when(addMoneyOrderRepository.existsByRazorpayPaymentId("pay_123")).thenReturn(false);
        when(razorpayPaymentGatewayProvider.verifyPaymentSignature(anyMap())).thenReturn(false);
        when(pgWalletRepository.findByUserId(userId)).thenReturn(Optional.of(pgWallet));

        PgWalletDtos.VerifyAddMoneyResponse res = pgWalletService.verifyAddMoneyPayment(
                userId,
                new PgWalletDtos.VerifyAddMoneyRequest("order_real_123", "pay_123", "bad_sig"),
                "127.0.0.1"
        );

        assertFalse(res.success());
        assertEquals(PgWalletOrderStatus.FAILED, order.getStatus());
        verify(pgWalletEntryRepository, never()).save(any());
    }

    @Test
    @DisplayName("Duplicate verification on already SUCCESS order is idempotent")
    void testDuplicateVerificationIdempotent() {
        PgWalletAddMoneyOrder order = new PgWalletAddMoneyOrder();
        order.setUser(user);
        order.setRazorpayOrderId("order_real_123");
        order.setRazorpayPaymentId("pay_123");
        order.setAmount(new BigDecimal("500.00"));
        order.setStatus(PgWalletOrderStatus.SUCCESS);

        when(addMoneyOrderRepository.findByRazorpayOrderIdWithLock("order_real_123")).thenReturn(Optional.of(order));
        when(pgWalletRepository.findByUserId(userId)).thenReturn(Optional.of(pgWallet));

        PgWalletDtos.VerifyAddMoneyResponse res = pgWalletService.verifyAddMoneyPayment(
                userId,
                new PgWalletDtos.VerifyAddMoneyRequest("order_real_123", "pay_123", "sig"),
                "127.0.0.1"
        );

        assertTrue(res.success());
        verify(pgWalletRepository, never()).save(any());
        verify(pgWalletEntryRepository, never()).save(any());
    }

    @Test
    @DisplayName("Webhook amount mismatch marks order FAILED and blocks credit")
    void testWebhookAmountMismatchBlocked() {
        PgWalletAddMoneyOrder order = new PgWalletAddMoneyOrder();
        order.setUser(user);
        order.setRazorpayOrderId("order_wh_1");
        order.setAmount(new BigDecimal("500.00"));
        order.setStatus(PgWalletOrderStatus.PENDING);

        String payload = """
                {
                  "event": "payment.captured",
                  "payload": {
                    "payment": {
                      "entity": {
                        "id": "pay_wh_1",
                        "order_id": "order_wh_1",
                        "amount": 10000,
                        "currency": "INR",
                        "status": "captured"
                      }
                    }
                  }
                }
                """;

        when(razorpayPaymentGatewayProvider.verifyWebhook(eq(payload), anyMap())).thenReturn(true);
        when(addMoneyOrderRepository.findByRazorpayOrderIdWithLock("order_wh_1")).thenReturn(Optional.of(order));

        pgWalletService.handleRazorpayWebhook(payload, Map.of("x-razorpay-signature", "sig"), "127.0.0.1");

        assertEquals(PgWalletOrderStatus.FAILED, order.getStatus());
        verify(pgWalletEntryRepository, never()).save(any());
    }

    @Test
    @DisplayName("Webhook payment.captured with exact amount credits PG Wallet")
    void testWebhookCapturedSuccess() {
        PgWalletAddMoneyOrder order = new PgWalletAddMoneyOrder();
        order.setUser(user);
        order.setRazorpayOrderId("order_wh_2");
        order.setAmount(new BigDecimal("250.00"));
        order.setStatus(PgWalletOrderStatus.PENDING);

        String payload = """
                {
                  "event": "payment.captured",
                  "payload": {
                    "payment": {
                      "entity": {
                        "id": "pay_wh_2",
                        "order_id": "order_wh_2",
                        "amount": 25000,
                        "currency": "INR",
                        "status": "captured"
                      }
                    }
                  }
                }
                """;

        when(razorpayPaymentGatewayProvider.verifyWebhook(eq(payload), anyMap())).thenReturn(true);
        when(addMoneyOrderRepository.findByRazorpayOrderIdWithLock("order_wh_2")).thenReturn(Optional.of(order));
        when(addMoneyOrderRepository.existsByRazorpayPaymentId("pay_wh_2")).thenReturn(false);
        when(pgWalletEntryRepository.findByIdempotencyKey("PG-ADD-order_wh_2")).thenReturn(Optional.empty());
        when(pgWalletRepository.findByUserIdWithLock(userId)).thenReturn(Optional.of(pgWallet));
        when(pgWalletEntryRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));

        pgWalletService.handleRazorpayWebhook(payload, Map.of("x-razorpay-signature", "sig"), "127.0.0.1");

        assertEquals(PgWalletOrderStatus.SUCCESS, order.getStatus());
        assertEquals(new BigDecimal("350.00"), pgWallet.getBalance());
    }

    @Test
    @DisplayName("Mock order verification is prohibited in prod profile")
    void testMockOrderBlockedInProd() {
        when(environment.getActiveProfiles()).thenReturn(new String[]{"prod"});
        assertThrows(IllegalArgumentException.class, () ->
                pgWalletService.verifyAddMoneyPayment(
                        userId,
                        new PgWalletDtos.VerifyAddMoneyRequest("order_mock_pg_123", "pay_123", "sig"),
                        "127.0.0.1"
                ));
    }
}
