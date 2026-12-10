package com.rupiksha.backend.service.impl;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.rupiksha.backend.api.dto.PgWalletDtos;
import com.rupiksha.backend.config.AppProperties;
import com.rupiksha.backend.domain.*;
import com.rupiksha.backend.integration.payment.RazorpayPaymentGatewayProvider;
import com.rupiksha.backend.repository.*;
import com.rupiksha.backend.service.PgWalletService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.core.env.Environment;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.*;

@Slf4j
@Service
@RequiredArgsConstructor
public class PgWalletServiceImpl implements PgWalletService {

    private final PgWalletRepository pgWalletRepository;
    private final PgWalletEntryRepository pgWalletEntryRepository;
    private final PgWalletAddMoneyOrderRepository addMoneyOrderRepository;
    private final WalletSplitAllocationRepository splitAllocationRepository;
    private final WalletRepository walletRepository;
    private final UserRepository userRepository;
    private final RazorpayPaymentGatewayProvider razorpayPaymentGatewayProvider;
    private final AppProperties appProperties;
    private final Environment environment;
    private final ObjectMapper objectMapper = new ObjectMapper();

    private static final BigDecimal MIN_ADD_AMOUNT = new BigDecimal("1.00");
    private static final BigDecimal MAX_ADD_AMOUNT = new BigDecimal("500000.00");

    private boolean isProdProfile() {
        return environment != null && List.of(environment.getActiveProfiles()).contains("prod");
    }

    private String generateReferenceNumber(String prefix) {
        String dateStr = LocalDate.now().format(DateTimeFormatter.ofPattern("yyyyMMdd"));
        String randStr = UUID.randomUUID().toString().replace("-", "").substring(0, 8).toUpperCase();
        return prefix + "-" + dateStr + "-" + randStr;
    }

    private String getEffectiveRazorpayKeyId() {
        if (appProperties.providers() != null && appProperties.providers().payment() != null) {
            String keyId = appProperties.providers().payment().keyId();
            if (keyId != null && !keyId.isBlank()) {
                return keyId;
            }
        }
        return "mock_key_id";
    }

    private boolean isRealRazorpayConfigured() {
        if (appProperties.providers() == null || appProperties.providers().payment() == null) {
            return false;
        }
        String keyId = appProperties.providers().payment().keyId();
        String keySecret = appProperties.providers().payment().keySecret();
        String providerName = appProperties.providers().payment().name();
        return keyId != null && !keyId.isBlank()
                && keySecret != null && !keySecret.isBlank()
                && !"mock".equalsIgnoreCase(keyId)
                && !"mock".equalsIgnoreCase(keySecret)
                && !"mock".equalsIgnoreCase(providerName);
    }

    @Override
    @Transactional
    public PgWallet getOrCreatePgWalletWithLock(UUID userId) {
        return pgWalletRepository.findByUserIdWithLock(userId).orElseGet(() -> {
            User user = userRepository.findById(userId)
                    .orElseThrow(() -> new IllegalArgumentException("User not found: " + userId));
            PgWallet wallet = new PgWallet();
            wallet.setUser(user);
            wallet.setBalance(BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP));
            wallet.setLockedBalance(BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP));
            wallet.setStatus(WalletStatus.ACTIVE);
            return pgWalletRepository.save(wallet);
        });
    }

    private PgWallet getOrCreatePgWalletReadOrInit(UUID userId) {
        return pgWalletRepository.findByUserId(userId).orElseGet(() -> getOrCreatePgWalletWithLock(userId));
    }

    @Override
    @Transactional
    public PgWalletDtos.PgWalletBalanceResponse getBalance(UUID userId) {
        User user = userRepository.findById(userId)
                .orElseThrow(() -> new IllegalArgumentException("User not found: " + userId));
        PgWallet pgWallet = getOrCreatePgWalletReadOrInit(userId);
        BigDecimal pgBal = pgWallet.getBalance() != null ? pgWallet.getBalance() : BigDecimal.ZERO;
        BigDecimal pgLocked = pgWallet.getLockedBalance() != null ? pgWallet.getLockedBalance() : BigDecimal.ZERO;
        BigDecimal pgAvail = pgBal.subtract(pgLocked).max(BigDecimal.ZERO);

        BigDecimal mainAvail = walletRepository.findByUserId(userId)
                .map(w -> w.getBalance().subtract(w.getLockedBalance()).max(BigDecimal.ZERO))
                .orElse(BigDecimal.ZERO);

        String primaryRole = user.getRoles().stream()
                .map(r -> r.getName().name())
                .findFirst()
                .orElse("RETAILER");

        return new PgWalletDtos.PgWalletBalanceResponse(
                user.getId().toString(),
                user.getUsername(),
                user.getFullName(),
                primaryRole,
                pgBal,
                pgLocked,
                pgAvail,
                pgWallet.getStatus().name(),
                mainAvail,
                mainAvail.add(pgAvail),
                false,
                false,
                pgWallet.getUpdatedAt()
        );
    }

    @Override
    @Transactional
    public PgWalletDtos.CreateAddMoneyOrderResponse createAddMoneyOrder(UUID userId, BigDecimal rawAmount, String ipAddress) {
        if (rawAmount == null) {
            throw new IllegalArgumentException("Amount is required");
        }
        if (rawAmount.stripTrailingZeros().scale() > 2) {
            throw new IllegalArgumentException("Amount cannot have more than 2 decimal places");
        }
        BigDecimal amount = rawAmount.setScale(2, RoundingMode.HALF_UP);
        if (amount.compareTo(MIN_ADD_AMOUNT) < 0 || amount.compareTo(MAX_ADD_AMOUNT) > 0) {
            throw new IllegalArgumentException("Amount must be between ₹1.00 and ₹5,00,000.00");
        }

        User user = userRepository.findById(userId)
                .orElseThrow(() -> new IllegalArgumentException("User not found"));

        PgWallet pgWallet = getOrCreatePgWalletWithLock(userId);
        if (pgWallet.getStatus() == WalletStatus.FROZEN || pgWallet.getStatus() == WalletStatus.BLOCKED) {
            throw new IllegalStateException("PG Wallet is frozen or blocked. Please contact support.");
        }

        String internalRef = generateReferenceNumber("PGORD");
        String orderId;

        if (isRealRazorpayConfigured()) {
            var providerRes = razorpayPaymentGatewayProvider.createOrder(internalRef, amount, "PG Wallet Add Money");
            orderId = providerRes.orderId();
        } else {
            if (isProdProfile()) {
                throw new IllegalStateException("Razorpay payment gateway is not configured in production");
            }
            orderId = "order_mock_pg_" + UUID.randomUUID().toString().replace("-", "").substring(0, 14);
            log.info("Mock Razorpay PG Wallet order created: {} for user {} amount ₹{}", orderId, user.getUsername(), amount);
        }

        PgWalletAddMoneyOrder order = new PgWalletAddMoneyOrder();
        order.setUser(user);
        order.setInternalRef(internalRef);
        order.setRazorpayOrderId(orderId);
        order.setAmount(amount);
        order.setCurrency("INR");
        order.setStatus(PgWalletOrderStatus.PENDING);
        order.setIpAddress(ipAddress);
        addMoneyOrderRepository.save(order);

        return new PgWalletDtos.CreateAddMoneyOrderResponse(
                true,
                orderId,
                internalRef,
                getEffectiveRazorpayKeyId(),
                amount,
                "INR",
                PgWalletOrderStatus.PENDING.name(),
                user.getFullName(),
                user.getMobile(),
                user.getEmail(),
                "Razorpay order created"
        );
    }

    @Override
    @Transactional
    public PgWalletDtos.VerifyAddMoneyResponse verifyAddMoneyPayment(
            UUID userId,
            PgWalletDtos.VerifyAddMoneyRequest request,
            String ipAddress) {

        String orderId = request.razorpayOrderId().trim();
        String paymentId = request.razorpayPaymentId().trim();
        String signature = request.razorpaySignature().trim();

        boolean isProd = isProdProfile();
        if (isProd && orderId.startsWith("order_mock_")) {
            log.error("SECURITY ALERT: Attempted mock PG wallet payment verification in production for order {}", orderId);
            throw new IllegalArgumentException("Mock payment verification is prohibited in production");
        }

        PgWalletAddMoneyOrder order = addMoneyOrderRepository.findByRazorpayOrderIdWithLock(orderId)
                .orElseThrow(() -> new IllegalArgumentException("PG Wallet order not found: " + orderId));

        if (!order.getUser().getId().equals(userId)) {
            log.warn("SECURITY ALERT: User {} attempted to verify PG Wallet order {} belonging to user {}",
                    userId, orderId, order.getUser().getId());
            throw new AccessDeniedException("You are not authorized to verify this payment order");
        }

        if (order.getStatus() == PgWalletOrderStatus.SUCCESS) {
            PgWallet wallet = getOrCreatePgWalletReadOrInit(userId);
            return new PgWalletDtos.VerifyAddMoneyResponse(
                    true,
                    "Payment already verified and credited",
                    PgWalletOrderStatus.SUCCESS.name(),
                    orderId,
                    order.getRazorpayPaymentId(),
                    order.getAmount(),
                    wallet.getBalance(),
                    order.getPgWalletEntry() != null ? order.getPgWalletEntry().getReferenceId() : null
            );
        }

        if (addMoneyOrderRepository.existsByRazorpayPaymentId(paymentId)) {
            throw new IllegalStateException("Razorpay payment ID has already been processed");
        }

        boolean isMock = !isProd && (!isRealRazorpayConfigured() || orderId.startsWith("order_mock_"));
        if (!isMock) {
            Map<String, Object> payload = Map.of(
                    "razorpay_order_id", orderId,
                    "razorpay_payment_id", paymentId,
                    "razorpay_signature", signature
            );
            boolean valid = razorpayPaymentGatewayProvider.verifyPaymentSignature(payload);
            if (!valid) {
                order.setStatus(PgWalletOrderStatus.FAILED);
                order.setFailureReason("Invalid Razorpay payment signature");
                addMoneyOrderRepository.save(order);
                log.warn("PG Wallet payment signature verification FAILED for order {} user {}", orderId, userId);
                return new PgWalletDtos.VerifyAddMoneyResponse(
                        false,
                        "Invalid payment signature",
                        PgWalletOrderStatus.FAILED.name(),
                        orderId,
                        paymentId,
                        BigDecimal.ZERO,
                        getOrCreatePgWalletReadOrInit(userId).getBalance(),
                        null
                );
            }
        }

        PgWalletEntry entry = creditPgWalletFromVerifiedOrder(order, paymentId, signature, ipAddress);
        return new PgWalletDtos.VerifyAddMoneyResponse(
                true,
                "PG Wallet credited successfully",
                PgWalletOrderStatus.SUCCESS.name(),
                orderId,
                paymentId,
                order.getAmount(),
                entry.getClosingBalance(),
                entry.getReferenceId()
        );
    }

    @Override
    @Transactional
    public void cancelAddMoneyOrder(UUID userId, String razorpayOrderId, String reason) {
        if (razorpayOrderId == null || razorpayOrderId.isBlank()) return;
        addMoneyOrderRepository.findByRazorpayOrderIdWithLock(razorpayOrderId.trim()).ifPresent(order -> {
            if (!order.getUser().getId().equals(userId)) {
                throw new AccessDeniedException("Unauthorized order cancellation");
            }
            if (order.getStatus() == PgWalletOrderStatus.PENDING) {
                order.setStatus(PgWalletOrderStatus.CANCELLED);
                order.setFailureReason(reason != null && !reason.isBlank() ? reason : "Cancelled by user");
                addMoneyOrderRepository.save(order);
            }
        });
    }

    @Override
    @Transactional
    public void handleRazorpayWebhook(String rawPayload, Map<String, String> headers, String ipAddress) {
        String webhookSecret = appProperties.providers() != null && appProperties.providers().payment() != null
                ? appProperties.providers().payment().webhookSecret() : null;
        boolean isProd = isProdProfile();
        boolean isMock = !isProd && (webhookSecret == null || webhookSecret.isBlank() || "mock".equalsIgnoreCase(webhookSecret));

        if (!isMock) {
            if (!razorpayPaymentGatewayProvider.verifyWebhook(rawPayload, headers)) {
                log.warn("SECURITY ALERT: Invalid Razorpay webhook signature on PG Wallet webhook");
                throw new IllegalArgumentException("Invalid Razorpay webhook signature");
            }
        }

        Map<String, Object> body;
        try {
            body = objectMapper.readValue(rawPayload, new TypeReference<>() {});
        } catch (Exception e) {
            throw new IllegalArgumentException("Invalid webhook JSON payload");
        }

        String event = String.valueOf(body.getOrDefault("event", ""));
        Object payloadObj = body.get("payload");
        if (!(payloadObj instanceof Map<?, ?> payloadMap)) return;
        Object paymentWrapperObj = payloadMap.get("payment");
        if (!(paymentWrapperObj instanceof Map<?, ?> paymentWrapper)) return;
        Object entityObj = paymentWrapper.get("entity");
        if (!(entityObj instanceof Map<?, ?> entity)) return;

        String orderId = entity.get("order_id") != null ? String.valueOf(entity.get("order_id")) : "";
        String paymentId = entity.get("id") != null ? String.valueOf(entity.get("id")) : "";
        String status = entity.get("status") != null ? String.valueOf(entity.get("status")) : "";
        String currency = entity.get("currency") != null ? String.valueOf(entity.get("currency")) : "";
        Object amountObj = entity.get("amount");

        if (orderId.isBlank()) {
            log.warn("PG Wallet webhook ignored: missing order_id");
            return;
        }

        Optional<PgWalletAddMoneyOrder> orderOpt = addMoneyOrderRepository.findByRazorpayOrderIdWithLock(orderId);
        if (orderOpt.isEmpty()) {
            // May belong to ID payment or another flow; ignore safely.
            log.debug("PG Wallet webhook order {} not found in pg_wallet_add_money_orders", orderId);
            return;
        }

        PgWalletAddMoneyOrder order = orderOpt.get();

        if ("payment.captured".equalsIgnoreCase(event) && "captured".equalsIgnoreCase(status)) {
            if (order.getStatus() == PgWalletOrderStatus.SUCCESS) {
                log.info("PG Wallet webhook duplicate ignored: order {} already SUCCESS", orderId);
                return;
            }
            if (!"INR".equalsIgnoreCase(currency)) {
                log.error("SECURITY ALERT: Currency mismatch on PG Wallet webhook for order {}: {}", orderId, currency);
                order.setStatus(PgWalletOrderStatus.FAILED);
                order.setFailureReason("Currency mismatch: " + currency);
                addMoneyOrderRepository.save(order);
                return;
            }
            if (amountObj instanceof Number num) {
                BigDecimal paidRupees = BigDecimal.valueOf(num.longValue())
                        .divide(BigDecimal.valueOf(100), 2, RoundingMode.HALF_UP);
                if (paidRupees.compareTo(order.getAmount()) != 0) {
                    log.error("SECURITY ALERT: Amount mismatch on PG Wallet webhook for order {}: expected ₹{}, got ₹{}",
                            orderId, order.getAmount(), paidRupees);
                    order.setStatus(PgWalletOrderStatus.FAILED);
                    order.setFailureReason("Amount mismatch: expected " + order.getAmount() + ", got " + paidRupees);
                    addMoneyOrderRepository.save(order);
                    return;
                }
            } else {
                log.warn("PG Wallet webhook missing numeric amount for order {}", orderId);
                return;
            }

            if (paymentId.isBlank()) {
                paymentId = "webhook_" + orderId;
            }
            if (addMoneyOrderRepository.existsByRazorpayPaymentId(paymentId)) {
                log.info("PG Wallet webhook ignored: paymentId {} already recorded", paymentId);
                return;
            }

            creditPgWalletFromVerifiedOrder(order, paymentId, "webhook_verified", ipAddress);
            log.info("PG Wallet order {} credited via verified Razorpay webhook", orderId);
        } else if ("payment.failed".equalsIgnoreCase(event) || "failed".equalsIgnoreCase(status)) {
            if (order.getStatus() != PgWalletOrderStatus.SUCCESS) {
                order.setStatus(PgWalletOrderStatus.FAILED);
                order.setFailureReason("Razorpay webhook reported payment failed");
                addMoneyOrderRepository.save(order);
            }
        }
    }

    private PgWalletEntry creditPgWalletFromVerifiedOrder(
            PgWalletAddMoneyOrder order,
            String paymentId,
            String signature,
            String ipAddress) {

        String idemKey = "PG-ADD-" + order.getRazorpayOrderId();
        Optional<PgWalletEntry> existingEntry = pgWalletEntryRepository.findByIdempotencyKey(idemKey);
        if (existingEntry.isPresent()) {
            order.setStatus(PgWalletOrderStatus.SUCCESS);
            if (order.getRazorpayPaymentId() == null) {
                order.setRazorpayPaymentId(paymentId);
            }
            order.setPgWalletEntry(existingEntry.get());
            addMoneyOrderRepository.save(order);
            return existingEntry.get();
        }

        PgWallet pgWallet = getOrCreatePgWalletWithLock(order.getUser().getId());
        if (pgWallet.getStatus() == WalletStatus.FROZEN || pgWallet.getStatus() == WalletStatus.BLOCKED) {
            throw new IllegalStateException("PG Wallet is frozen or blocked");
        }

        BigDecimal opening = pgWallet.getBalance();
        BigDecimal closing = opening.add(order.getAmount());
        pgWallet.setBalance(closing);
        pgWalletRepository.save(pgWallet);

        PgWalletEntry entry = new PgWalletEntry();
        entry.setPgWallet(pgWallet);
        entry.setUser(order.getUser());
        entry.setEntryType(PgWalletEntryType.CREDIT);
        entry.setTransactionSource(PgWalletTransactionSource.RAZORPAY_ADD_MONEY);
        entry.setAmount(order.getAmount());
        entry.setOpeningBalance(opening);
        entry.setClosingBalance(closing);
        entry.setReferenceId(generateReferenceNumber("PGW"));
        entry.setRazorpayOrderId(order.getRazorpayOrderId());
        entry.setRazorpayPaymentId(paymentId);
        entry.setStatus(WalletTransactionStatus.SUCCESS);
        entry.setDescription("PG Wallet Add Money via Razorpay (" + order.getRazorpayOrderId() + ")");
        entry.setIdempotencyKey(idemKey);
        entry.setIpAddress(ipAddress);
        entry = pgWalletEntryRepository.save(entry);

        order.setStatus(PgWalletOrderStatus.SUCCESS);
        order.setRazorpayPaymentId(paymentId);
        order.setRazorpaySignature(signature);
        order.setPaidAt(Instant.now());
        order.setPgWalletEntry(entry);
        addMoneyOrderRepository.save(order);

        return entry;
    }

    @Override
    @Transactional
    public PgWalletEntry debitForEligibleService(
            UUID userId,
            BigDecimal amount,
            String description,
            String businessTxnRef,
            String idempotencyKey,
            String ipAddress) {

        if (amount == null || amount.compareTo(BigDecimal.ZERO) <= 0) {
            throw new IllegalArgumentException("PG Wallet debit amount must be positive");
        }
        Optional<PgWalletEntry> existing = pgWalletEntryRepository.findByIdempotencyKey(idempotencyKey);
        if (existing.isPresent()) {
            return existing.get();
        }

        PgWallet pgWallet = getOrCreatePgWalletWithLock(userId);
        if (pgWallet.getStatus() == WalletStatus.FROZEN || pgWallet.getStatus() == WalletStatus.BLOCKED
                || pgWallet.getStatus() == WalletStatus.SUSPENDED) {
            throw new IllegalStateException("PG Wallet is not active for debits");
        }

        BigDecimal available = pgWallet.getBalance().subtract(pgWallet.getLockedBalance());
        if (available.compareTo(amount) < 0) {
            throw new IllegalArgumentException("Insufficient PG Wallet balance");
        }

        BigDecimal opening = pgWallet.getBalance();
        BigDecimal closing = opening.subtract(amount);
        pgWallet.setBalance(closing);
        pgWalletRepository.save(pgWallet);

        PgWalletEntry entry = new PgWalletEntry();
        entry.setPgWallet(pgWallet);
        entry.setUser(pgWallet.getUser());
        entry.setEntryType(PgWalletEntryType.DEBIT);
        entry.setTransactionSource(PgWalletTransactionSource.SERVICE_DEBIT);
        entry.setAmount(amount);
        entry.setOpeningBalance(opening);
        entry.setClosingBalance(closing);
        entry.setReferenceId(generateReferenceNumber("PGD"));
        entry.setLinkedBusinessTxnRef(businessTxnRef);
        entry.setStatus(WalletTransactionStatus.SUCCESS);
        entry.setDescription(sanitizeDesc(description));
        entry.setIdempotencyKey(idempotencyKey);
        entry.setIpAddress(ipAddress);
        return pgWalletEntryRepository.save(entry);
    }

    @Override
    @Transactional
    public PgWalletEntry refundForEligibleService(
            UUID userId,
            BigDecimal amount,
            String description,
            String businessTxnRef,
            PgWalletEntry originalDebitEntry,
            String idempotencyKey,
            String ipAddress) {

        if (amount == null || amount.compareTo(BigDecimal.ZERO) <= 0) {
            throw new IllegalArgumentException("PG Wallet refund amount must be positive");
        }
        Optional<PgWalletEntry> existing = pgWalletEntryRepository.findByIdempotencyKey(idempotencyKey);
        if (existing.isPresent()) {
            return existing.get();
        }

        PgWallet pgWallet = getOrCreatePgWalletWithLock(userId);
        BigDecimal opening = pgWallet.getBalance();
        BigDecimal closing = opening.add(amount);
        pgWallet.setBalance(closing);
        pgWalletRepository.save(pgWallet);

        PgWalletEntry entry = new PgWalletEntry();
        entry.setPgWallet(pgWallet);
        entry.setUser(pgWallet.getUser());
        entry.setEntryType(PgWalletEntryType.REVERSAL);
        entry.setTransactionSource(PgWalletTransactionSource.SERVICE_REFUND);
        entry.setAmount(amount);
        entry.setOpeningBalance(opening);
        entry.setClosingBalance(closing);
        entry.setReferenceId(generateReferenceNumber("PGR"));
        entry.setLinkedBusinessTxnRef(businessTxnRef);
        entry.setLinkedOriginalEntry(originalDebitEntry);
        entry.setStatus(WalletTransactionStatus.SUCCESS);
        entry.setDescription(sanitizeDesc(description));
        entry.setIdempotencyKey(idempotencyKey);
        entry.setIpAddress(ipAddress);
        return pgWalletEntryRepository.save(entry);
    }

    @Override
    @Transactional(readOnly = true)
    public Page<PgWalletDtos.PgWalletHistoryEntryResponse> getHistory(
            UUID userId,
            String entryType,
            String source,
            String status,
            String search,
            String startDate,
            String endDate,
            Pageable pageable) {
        return queryHistory(userId, entryType, source, status, search, startDate, endDate, pageable);
    }

    @Override
    @Transactional(readOnly = true)
    public List<PgWalletDtos.AdminPgWalletSummaryResponse> getAdminWalletsList() {
        return pgWalletRepository.findAll().stream()
                .map(w -> {
                    User u = w.getUser();
                    String role = u.getRoles().stream().map(r -> r.getName().name()).findFirst().orElse("RETAILER");
                    return new PgWalletDtos.AdminPgWalletSummaryResponse(
                            w.getId().toString(),
                            u.getId().toString(),
                            u.getUsername(),
                            u.getFullName(),
                            u.getMobile(),
                            role,
                            w.getBalance(),
                            w.getLockedBalance(),
                            w.getStatus().name(),
                            w.getUpdatedAt()
                    );
                })
                .toList();
    }

    @Override
    @Transactional(readOnly = true)
    public Page<PgWalletDtos.PgWalletHistoryEntryResponse> getAdminHistory(
            UUID userId,
            String entryType,
            String source,
            String status,
            String search,
            String startDate,
            String endDate,
            Pageable pageable) {
        return queryHistory(userId, entryType, source, status, search, startDate, endDate, pageable);
    }

    private Page<PgWalletDtos.PgWalletHistoryEntryResponse> queryHistory(
            UUID userId,
            String entryTypeStr,
            String sourceStr,
            String statusStr,
            String searchStr,
            String startDateStr,
            String endDateStr,
            Pageable pageable) {

        PgWalletEntryType entryType = parseEnum(PgWalletEntryType.class, entryTypeStr);
        PgWalletTransactionSource source = parseEnum(PgWalletTransactionSource.class, sourceStr);
        WalletTransactionStatus status = parseEnum(WalletTransactionStatus.class, statusStr);

        Instant startInstant = parseStartDate(startDateStr);
        Instant endInstant = parseEndDate(endDateStr);
        String search = (searchStr != null && !searchStr.isBlank())
                ? "%" + searchStr.trim().toLowerCase(Locale.ROOT) + "%"
                : null;

        Page<PgWalletEntry> page = pgWalletEntryRepository.findWithFilters(
                userId, entryType, source, status, startInstant, endInstant, search, pageable
        );

        return page.map(entry -> {
            BigDecimal mainPortion = null;
            BigDecimal pgPortion = null;
            if (entry.getLinkedBusinessTxnRef() != null && !entry.getLinkedBusinessTxnRef().isBlank()) {
                Optional<WalletSplitAllocation> splitOpt = splitAllocationRepository.findByBusinessTxnRef(entry.getLinkedBusinessTxnRef());
                if (splitOpt.isPresent()) {
                    mainPortion = splitOpt.get().getMainWalletDebited();
                    pgPortion = splitOpt.get().getPgWalletDebited();
                }
            }
            return new PgWalletDtos.PgWalletHistoryEntryResponse(
                    entry.getId().toString(),
                    entry.getReferenceId(),
                    entry.getEntryType().name(),
                    entry.getTransactionSource().name(),
                    entry.getAmount(),
                    entry.getOpeningBalance(),
                    entry.getClosingBalance(),
                    entry.getStatus().name(),
                    entry.getDescription(),
                    entry.getLinkedBusinessTxnRef(),
                    entry.getRazorpayOrderId(),
                    entry.getRazorpayPaymentId(),
                    mainPortion,
                    pgPortion,
                    entry.getCreatedAt()
            );
        });
    }

    private <E extends Enum<E>> E parseEnum(Class<E> enumClass, String val) {
        if (val == null || val.isBlank() || "ALL".equalsIgnoreCase(val.trim())) return null;
        try {
            return Enum.valueOf(enumClass, val.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    private Instant parseStartDate(String s) {
        if (s == null || s.isBlank()) return null;
        try {
            if (s.length() == 10) {
                return LocalDate.parse(s).atStartOfDay(ZoneId.systemDefault()).toInstant();
            }
            return Instant.parse(s);
        } catch (Exception e) {
            return null;
        }
    }

    private Instant parseEndDate(String s) {
        if (s == null || s.isBlank()) return null;
        try {
            if (s.length() == 10) {
                return LocalDate.parse(s).plusDays(1).atStartOfDay(ZoneId.systemDefault()).toInstant().minusMillis(1);
            }
            return Instant.parse(s);
        } catch (Exception e) {
            return null;
        }
    }

    private String sanitizeDesc(String desc) {
        if (desc == null || desc.isBlank()) return "PG Wallet Transaction";
        return desc.length() <= 255 ? desc : desc.substring(0, 252) + "...";
    }
}
