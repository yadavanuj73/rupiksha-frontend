package com.rupiksha.backend.service.impl;

import com.rupiksha.backend.api.dto.BbpsDtos;
import com.rupiksha.backend.api.dto.WalletDtos;
import com.rupiksha.backend.domain.*;
import com.rupiksha.backend.integration.bbps.BillAvenueClient;
import com.rupiksha.backend.integration.bbps.BillAvenueTimeoutException;
import com.rupiksha.backend.integration.bbps.dto.BillAvenueDtos;
import com.rupiksha.backend.integration.bbps.util.BillAvenueCryptoUtil;
import com.rupiksha.backend.repository.BbpsTransactionRepository;
import com.rupiksha.backend.repository.TxnRepository;
import com.rupiksha.backend.repository.UserRepository;
import com.rupiksha.backend.repository.UserServiceRepository;
import com.rupiksha.backend.service.BbpsService;
import com.rupiksha.backend.integration.bbps.ElectricityBillerRegistry;
import com.rupiksha.backend.integration.bbps.LoanBillerRegistry;
import com.rupiksha.backend.integration.bbps.CreditCardBillerRegistry;
import com.rupiksha.backend.integration.bbps.FastagBillerRegistry;
import com.rupiksha.backend.integration.bbps.AgentCollectionBillerRegistry;
import com.rupiksha.backend.service.WalletService;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.*;

@Slf4j
@Service
@RequiredArgsConstructor
public class BbpsServiceImpl implements BbpsService {

    private final BillAvenueClient billAvenueClient;
    private final BbpsTransactionRepository bbpsTransactionRepository;
    private final TxnRepository txnRepository;
    private final UserRepository userRepository;
    private final UserServiceRepository userServiceRepository;
    private final WalletService walletService;
    private final ElectricityBillerRegistry electricityBillerRegistry;
    private final LoanBillerRegistry loanBillerRegistry;
    private final CreditCardBillerRegistry creditCardBillerRegistry;
    private final FastagBillerRegistry fastagBillerRegistry;
    private final AgentCollectionBillerRegistry agentCollectionBillerRegistry;
    private final com.rupiksha.backend.service.CommissionService commissionService;
    private final ObjectMapper objectMapper;
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private com.rupiksha.backend.service.CompositeWalletService compositeWalletService;

    private BigDecimal getAvailableSpendableBalance(UUID userId) {
        if (compositeWalletService != null) {
            return compositeWalletService.getCombinedAvailableBalance(userId);
        }
        WalletDtos.WalletBalanceResponse balanceResponse = walletService.getBalance(userId.toString());
        return balanceResponse.availableBalance() != null ? balanceResponse.availableBalance() : BigDecimal.ZERO;
    }

    private void debitSpendableWallet(
            UUID userId,
            BigDecimal amount,
            String narration,
            WalletTransactionContext context,
            String serviceName,
            String clientIp,
            String debitRef) {
        if (compositeWalletService != null) {
            compositeWalletService.debitEligibleService(
                    userId, amount, narration, context, serviceName, debitRef,
                    clientIp != null ? clientIp : "127.0.0.1", debitRef);
        } else {
            walletService.debitForService(
                    userId, amount, narration, context, serviceName,
                    clientIp != null ? clientIp : "127.0.0.1", debitRef);
        }
    }

    private void refundSpendableWallet(
            UUID userId,
            BigDecimal amount,
            String narration,
            String businessTxnRef,
            WalletTransactionContext context,
            String serviceName,
            String clientIp,
            String refundRef) {
        if (compositeWalletService != null) {
            compositeWalletService.refundEligibleService(
                    userId, amount, narration, businessTxnRef, context, serviceName,
                    clientIp != null ? clientIp : "127.0.0.1", refundRef);
        } else {
            walletService.refundForService(
                    userId, amount, narration, businessTxnRef, context, serviceName,
                    clientIp != null ? clientIp : "127.0.0.1", refundRef);
        }
    }
    private final Map<String, BillAvenueDtos.BillFetchResponse> fetchCache = new java.util.concurrent.ConcurrentHashMap<>();

    @org.springframework.beans.factory.annotation.Value("${billavenue.biller.jio:BILAVJIO000001}")
    private String billerJio;

    @org.springframework.beans.factory.annotation.Value("${billavenue.biller.airtel:BILAVAIRTEL001}")
    private String billerAirtel;

    @org.springframework.beans.factory.annotation.Value("${billavenue.biller.vi:VODA00000NAT01}")
    private String billerVi;

    @org.springframework.beans.factory.annotation.Value("${billavenue.biller.bsnl:BSNL00000NATHL}")
    private String billerBsnl;

    @org.springframework.beans.factory.annotation.Value("${billavenue.biller.mtnl:MTNL00000DEL01}")
    private String billerMtnl;

    public String resolveBillAvenueBillerId(String billerId) {
        if (billerId == null || billerId.isBlank()) return billerAirtel != null ? billerAirtel : "BILAVAIRTEL001";
        String upper = billerId.trim().toUpperCase();
        if (upper.contains("JIO")) {
            if (billerJio != null && !billerJio.isBlank() && billerJio.trim().length() == 14) {
                return billerJio.trim();
            }
            return "BILAVJIO000001";
        }
        if (upper.contains("AIRTEL")) {
            if (billerAirtel != null && !billerAirtel.isBlank() && billerAirtel.trim().length() == 14) {
                return billerAirtel.trim();
            }
            return "BILAVAIRTEL001";
        }
        if (upper.contains("VI") || upper.contains("VODA")) {
            if (billerVi != null && !billerVi.isBlank() && billerVi.trim().length() == 14) {
                return billerVi.trim();
            }
            return "VODA00000NAT01";
        }
        if (upper.contains("BSNL")) {
            if (billerBsnl != null && !billerBsnl.isBlank() && billerBsnl.trim().length() == 14) {
                return billerBsnl.trim();
            }
            return "BSNL00000NATHL";
        }
        if (upper.contains("MTNL")) {
            if (billerMtnl != null && !billerMtnl.isBlank() && billerMtnl.trim().length() == 14) {
                return billerMtnl.trim();
            }
            return "MTNL00000DEL01";
        }
        return billerId.trim();
    }

    private String cleanCircle(String circle) {
        if (circle == null || circle.isBlank()) return null;
        String trimmed = circle.trim();
        if (trimmed.length() > 20) {
            trimmed = trimmed.substring(0, 20).trim();
        }
        return trimmed.isEmpty() ? null : trimmed;
    }

    private static final List<String> ALL_CIRCLES = List.of(
            "Delhi & NCR", "Mumbai", "Maharashtra & Goa", "Gujarat", "Uttar Pradesh (East)",
            "Uttar Pradesh (West)", "Bihar & Jharkhand", "West Bengal", "Kolkata", "Rajasthan",
            "Punjab", "Haryana", "Madhya Pradesh & Chhattisgarh", "Karnataka", "Tamil Nadu",
            "Chennai", "Andhra Pradesh & Telangana", "Kerala", "Assam", "North East", "Odisha",
            "Jammu & Kashmir", "Himachal Pradesh"
    );

    @Override
    public List<BbpsDtos.OperatorInfo> getMobilePrepaidOperators() {
        return List.of(
                BbpsDtos.OperatorInfo.builder()
                        .billerId("BILAVAIRTEL001")
                        .operatorName("Airtel")
                        .operatorAlias("Airtel Prepaid")
                        .category("Mobile Prepaid")
                        .billerFetchRequirement("NOT_SUPPORTED")
                        .supportBillValidation("OPTIONAL")
                        .supportedCircles(ALL_CIRCLES)
                        .inputParams(List.of(
                                BbpsDtos.InputParamInfo.builder().paramName("Mobile Number").dataType("NUMERIC").optional(false).minLength(10).maxLength(10).build(),
                                BbpsDtos.InputParamInfo.builder().paramName("Location").dataType("ALPHANUMERIC").optional(false).minLength(2).maxLength(50).build()
                        ))
                        .build(),
                BbpsDtos.OperatorInfo.builder()
                        .billerId("BILAVJIO000001")
                        .operatorName("Jio")
                        .operatorAlias("Reliance Jio Prepaid")
                        .category("Mobile Prepaid")
                        .billerFetchRequirement("NOT_SUPPORTED")
                        .supportBillValidation("OPTIONAL")
                        .supportedCircles(ALL_CIRCLES)
                        .inputParams(List.of(
                                BbpsDtos.InputParamInfo.builder().paramName("Mobile Number").dataType("NUMERIC").optional(false).minLength(10).maxLength(10).build(),
                                BbpsDtos.InputParamInfo.builder().paramName("Location").dataType("ALPHANUMERIC").optional(false).minLength(2).maxLength(50).build()
                        ))
                        .build(),
                BbpsDtos.OperatorInfo.builder()
                        .billerId("BILAVVI0000001")
                        .operatorName("Vi")
                        .operatorAlias("Vodafone Idea Prepaid")
                        .category("Mobile Prepaid")
                        .billerFetchRequirement("NOT_SUPPORTED")
                        .supportBillValidation("OPTIONAL")
                        .supportedCircles(ALL_CIRCLES)
                        .inputParams(List.of(
                                BbpsDtos.InputParamInfo.builder().paramName("Mobile Number").dataType("NUMERIC").optional(false).minLength(10).maxLength(10).build(),
                                BbpsDtos.InputParamInfo.builder().paramName("Location").dataType("ALPHANUMERIC").optional(false).minLength(2).maxLength(50).build()
                        ))
                        .build(),
                BbpsDtos.OperatorInfo.builder()
                        .billerId("BILAVBSNL00001")
                        .operatorName("BSNL")
                        .operatorAlias("BSNL Prepaid")
                        .category("Mobile Prepaid")
                        .billerFetchRequirement("NOT_SUPPORTED")
                        .supportBillValidation("OPTIONAL")
                        .supportedCircles(ALL_CIRCLES)
                        .inputParams(List.of(
                                BbpsDtos.InputParamInfo.builder().paramName("Mobile Number").dataType("NUMERIC").optional(false).minLength(10).maxLength(10).build(),
                                BbpsDtos.InputParamInfo.builder().paramName("Location").dataType("ALPHANUMERIC").optional(false).minLength(2).maxLength(50).build()
                        ))
                        .build(),
                BbpsDtos.OperatorInfo.builder()
                        .billerId("BILAVMTNL00001")
                        .operatorName("MTNL")
                        .operatorAlias("MTNL Prepaid")
                        .category("Mobile Prepaid")
                        .billerFetchRequirement("NOT_SUPPORTED")
                        .supportBillValidation("OPTIONAL")
                        .supportedCircles(List.of("Delhi & NCR", "Mumbai"))
                        .inputParams(List.of(
                                BbpsDtos.InputParamInfo.builder().paramName("Mobile Number").dataType("NUMERIC").optional(false).minLength(10).maxLength(10).build(),
                                BbpsDtos.InputParamInfo.builder().paramName("Location").dataType("ALPHANUMERIC").optional(false).minLength(2).maxLength(50).build()
                        ))
                        .build()
        );
    }

    @Override
    public List<BbpsDtos.PlanInfo> getRechargePlans(String billerId, String circle) {
        // Try live Plan Pull API from BillAvenue first
        try {
            BillAvenueDtos.PlanPullResponse livePlans = billAvenueClient.pullPlans(billerId);
            if (livePlans != null && livePlans.getPlanDetails() != null && !livePlans.getPlanDetails().isEmpty()) {
                List<BbpsDtos.PlanInfo> result = new ArrayList<>();
                for (BillAvenueDtos.PlanDetail detail : livePlans.getPlanDetails()) {
                    if ("ACTIVE".equalsIgnoreCase(detail.getStatus())) {
                        String validity = "NA";
                        if (detail.getPlanAddnlInfo() != null && detail.getPlanAddnlInfo().getParamTag() != null) {
                            for (BillAvenueDtos.ParamTag tag : detail.getPlanAddnlInfo().getParamTag()) {
                                if ("Plan duration".equalsIgnoreCase(tag.getParamName())) {
                                    validity = tag.getParamValue();
                                }
                            }
                        }
                        result.add(BbpsDtos.PlanInfo.builder()
                                .planId(detail.getPlanId())
                                .billerId(detail.getBillerId())
                                .categoryType(detail.getCategoryType() != null ? detail.getCategoryType() : "Popular")
                                .categorySubType(detail.getCategorySubType())
                                .amount(BigDecimal.valueOf(detail.getAmountInRupees()))
                                .validity(validity)
                                .description(detail.getPlanDesc())
                                .build());
                    }
                }
                if (!result.isEmpty()) {
                    return result;
                }
            }
        } catch (Exception e) {
            log.warn("Live plan pull returned exception: {}. Serving verified catalog plans.", e.getMessage());
        }

        // Return verified operator plans curated for the operator/circle
        return getCuratedPlans(billerId);
    }

    @Override
    @Transactional
    public BbpsDtos.RechargeResponse recharge(UUID userId, BbpsDtos.RechargeRequest request, String clientIp) {
        User user = userRepository.findById(userId)
                .orElseThrow(() -> new IllegalArgumentException("User not found"));

        // 1. Verify service permission in user_services
        boolean isServiceEnabled = userServiceRepository.findByUserIdAndServiceType(userId, ServiceType.BBPS)
                .map(UserService::getIsEnabled)
                .orElse(true);

        if (!isServiceEnabled) {
            log.warn("BBPS service disabled for user: {}", userId);
            throw new IllegalStateException("BBPS service is disabled for your account by administrator");
        }

        // 2. Validate input
        if (request.getMobileNumber() == null || !request.getMobileNumber().matches("^[6-9]\\d{9}$")) {
            throw new IllegalArgumentException("Valid 10-digit Indian mobile number starting with 6-9 is required");
        }
        if (request.getAmount() == null || request.getAmount().compareTo(BigDecimal.ZERO) <= 0) {
            throw new IllegalArgumentException("Recharge amount must be greater than zero");
        }

        // 3. Server-enforced Idempotency check
        String idempotencyKey = request.getIdempotencyKey();
        if (idempotencyKey == null || idempotencyKey.isBlank()) {
            idempotencyKey = "BBPS-IDEM-" + UUID.randomUUID();
        }

        Optional<BbpsTransaction> existingOpt = bbpsTransactionRepository.findByIdempotencyKey(idempotencyKey);
        if (existingOpt.isPresent()) {
            BbpsTransaction existing = existingOpt.get();
            log.info("Idempotent request duplicate detected for key: {}. Returning existing status: {}",
                    idempotencyKey, existing.getStatus());

            WalletDtos.WalletBalanceResponse currentBal = walletService.getBalance(userId.toString());
            return BbpsDtos.RechargeResponse.builder()
                    .success("SUCCESS".equals(existing.getStatus()))
                    .transactionId(existing.getId().toString())
                    .merchantRefNo(existing.getMerchantRefNo())
                    .providerTxnId(existing.getProviderTxnId())
                    .approvalRefNo(existing.getApprovalRefNo())
                    .status(existing.getStatus())
                    .amount(existing.getAmount())
                    .mobileNumber(existing.getMobileNumber())
                    .billerName(existing.getBillerName())
                    .circle(existing.getCircle())
                    .message(existing.getProviderMessage() != null ? existing.getProviderMessage() : "Existing transaction returned")
                    .walletBalance(currentBal.balance())
                    .createdAt(existing.getCreatedAt())
                    .build();
        }

        // 4. Authoritative backend wallet balance enforcement
        BigDecimal availableBalance = getAvailableSpendableBalance(userId);
        if (availableBalance.compareTo(request.getAmount()) < 0) {
            log.warn("Insufficient wallet balance for user {}. Required: {}, Available: {}",
                    userId, request.getAmount(), availableBalance);
            throw new IllegalStateException("Insufficient wallet balance. Available: ₹" + availableBalance + ", Required: ₹" + request.getAmount());
        }

        // 5. Generate unique references
        String requestId = BillAvenueCryptoUtil.generateRequestId();
        String merchantRefNo = "BBPSMP" + System.currentTimeMillis() + UUID.randomUUID().toString().replaceAll("-", "").substring(0, 6).toUpperCase();
        String billerName = resolveBillerName(request.getBillerId());

        // 6. Persist Core Txn and BbpsTransaction in INITIATED state
        Txn txn = new Txn();
        txn.setUser(user);
        txn.setAmount(request.getAmount());
        txn.setServiceType("BBPS_MOBILE_PREPAID");
        txn.setStatus(TransactionStatus.INITIATED);
        txn.setIdempotencyKey(idempotencyKey);
        txn = txnRepository.save(txn);

        BbpsTransaction bbpsTxn = new BbpsTransaction();
        bbpsTxn.setUser(user);
        bbpsTxn.setTxn(txn);
        bbpsTxn.setIdempotencyKey(idempotencyKey);
        bbpsTxn.setRequestId(requestId);
        bbpsTxn.setMerchantRefNo(merchantRefNo);
        bbpsTxn.setCategory("Mobile Prepaid");
        bbpsTxn.setBillerId(request.getBillerId());
        bbpsTxn.setBillerName(billerName);
        bbpsTxn.setCircle(request.getCircle());
        bbpsTxn.setMobileNumber(request.getMobileNumber());
        bbpsTxn.setPlanId(request.getPlanId());
        bbpsTxn.setPlanDescription(request.getPlanDescription());
        bbpsTxn.setAmount(request.getAmount());
        bbpsTxn.setStatus("INITIATED");
        bbpsTxn = bbpsTransactionRepository.save(bbpsTxn);

        // 7. Atomically debit wallet using ledger-safe service debit
        String debitRef = txn.getId().toString();
        try {
            debitSpendableWallet(
                    userId,
                    request.getAmount(),
                    "BBPS Mobile Recharge - " + billerName + " (" + request.getMobileNumber() + ")",
                    WalletTransactionContext.BBPS_PAYMENT,
                    "BBPS",
                    clientIp != null ? clientIp : "127.0.0.1",
                    debitRef
            );
            bbpsTxn.setWalletDebitRef(debitRef);
            bbpsTxn = bbpsTransactionRepository.save(bbpsTxn);
        } catch (Exception e) {
            log.error("Failed to debit wallet for BBPS recharge. MerchantRef: {}", merchantRefNo, e);
            txn.setStatus(TransactionStatus.FAILED);
            txnRepository.save(txn);

            bbpsTxn.setStatus("FAILED");
            bbpsTxn.setProviderMessage("Wallet debit failed: " + e.getMessage());
            bbpsTransactionRepository.save(bbpsTxn);

            throw new IllegalStateException("Wallet debit failed: " + e.getMessage());
        }

        // 8. Submit provider request to BillAvenue
        // IMPORTANT: BillAvenue expects amount in PAISE per Section 4.3 (Page 39) & Section 3.0 (Page 7) of the API doc.
        long paise = request.getAmount().multiply(BigDecimal.valueOf(100)).longValue();
        String amountInPaise = String.valueOf(paise);
        String resolvedBillerId = resolveBillAvenueBillerId(request.getBillerId());

        String mode = billAvenueClient.getPaymentMode();
        if (mode == null || mode.isBlank()) {
            mode = "Cash";
        }

        String initChannel = billAvenueClient.getInitChannel();
        if (initChannel == null || initChannel.isBlank()) {
            initChannel = "AGT";
        }

        // Align channel and payment mode per BillAvenue Section 5.0 / 6.0 & Page 23 Remitter Info rules:
        // AGT channel is for agents/retailers (Agent ID CC01BP66AGTU00000001) and supports Cash.
        // For Cash, Payment Account Info MUST be "Cash Payment" per Page 23 table.
        // For Wallet, initChannel is INT, Payment Account Info is "Paytm|" + senderMobile.
        // For UPI, initChannel is INT, Payment Account Info is senderMobile + "@upi".
        String paymentAccountInfo;
        String senderMobile = (user.getMobile() != null && !user.getMobile().isBlank()) ? user.getMobile().trim() : request.getMobileNumber().trim();

        if ("Cash".equalsIgnoreCase(mode)) {
            initChannel = "AGT";
            mode = "Cash";
            paymentAccountInfo = "Cash Payment";
        } else if ("Wallet".equalsIgnoreCase(mode)) {
            initChannel = "INT";
            paymentAccountInfo = "Paytm|" + senderMobile;
        } else if ("UPI".equalsIgnoreCase(mode)) {
            initChannel = "INT";
            paymentAccountInfo = senderMobile.contains("@") ? senderMobile : (senderMobile + "@upi");
        } else {
            // Default to Cash for AGT agent
            mode = "Cash";
            initChannel = "AGT";
            paymentAccountInfo = "Cash Payment";
        }

        // Sanitize client IP: must be IPv4 between 7 and 15 chars per Page 35 (<ip> tag validation)
        String sanitizedIp = (clientIp != null && clientIp.matches("^\\d{1,3}\\.\\d{1,3}\\.\\d{1,3}\\.\\d{1,3}$"))
                ? clientIp
                : "103.108.7.127";

        List<BillAvenueDtos.InputParam> inputs = new ArrayList<>();
        inputs.add(BillAvenueDtos.InputParam.builder().paramName("Mobile Number").paramValue(request.getMobileNumber().trim()).build());
        // Location is ONLY accepted/configured for Airtel (BILAVAIRTEL001).
        // Passing Location for Jio (BILAVJIO000001), Vi (VODA00000NAT01), BSNL, etc. causes BillAvenue to return:
        // "Invalid parameter combination or missing input parameter (Code: 202)".
        if ("BILAVAIRTEL001".equalsIgnoreCase(resolvedBillerId)) {
            String loc = cleanCircle(request.getCircle());
            if (loc != null && !loc.isBlank()) {
                inputs.add(BillAvenueDtos.InputParam.builder().paramName("Location").paramValue(loc).build());
            }
        }

        // Step 1: Best-effort BillFetch per BillAvenue mobile recharge integration (Section 3 of PHP reference)
        BillAvenueDtos.BillFetchResponse fetchResp = null;
        try {
            fetchResp = billAvenueClient.fetchBill(resolvedBillerId, inputs, request.getMobileNumber().trim(), sanitizedIp);
            if (fetchResp != null) {
                log.info("BillFetch response for biller: {}, code: {}, reason: {}",
                        resolvedBillerId, fetchResp.getResponseCode(), fetchResp.getResponseReason());
            }
        } catch (Exception e) {
            log.warn("BillFetch for prepaid biller {} had exception (proceeding to pay): {}", resolvedBillerId, e.getMessage());
        }

        String effectiveRequestId = (fetchResp != null && fetchResp.isSuccess() && fetchResp.getFetchRequestId() != null && !fetchResp.getFetchRequestId().isBlank())
                ? fetchResp.getFetchRequestId()
                : requestId;
        long billerRespPaise = (fetchResp != null && fetchResp.isSuccess() && fetchResp.getBillAmountPaise() > 0)
                ? fetchResp.getBillAmountPaise()
                : paise;
        String billDate = (fetchResp != null && fetchResp.isSuccess()) ? fetchResp.getBillDate() : null;
        String billNumber = (fetchResp != null && fetchResp.isSuccess()) ? fetchResp.getBillNumber() : null;
        String dueDate = (fetchResp != null && fetchResp.isSuccess()) ? fetchResp.getDueDate() : null;
        String billPeriod = (fetchResp != null && fetchResp.isSuccess() && fetchResp.getBillPeriod() != null && !fetchResp.getBillPeriod().isBlank())
                ? fetchResp.getBillPeriod()
                : "NA";
        String customerName = (fetchResp != null && fetchResp.isSuccess() && fetchResp.getCustomerName() != null && !fetchResp.getCustomerName().isBlank())
                ? fetchResp.getCustomerName()
                : (user.getFullName() != null && !user.getFullName().isBlank() ? user.getFullName().trim() : "Retailer Customer");
        List<BillAvenueDtos.InfoItem> addnlInfo = (fetchResp != null && fetchResp.isSuccess()) ? fetchResp.getAdditionalInfo() : null;

        String remitterName = (user.getFullName() != null && !user.getFullName().isBlank()) ? user.getFullName().trim() : "Rupiksha Retailer";

        // Step 2: Build XML Payment request matching the working PHP reference structure
        BillAvenueDtos.BillPayXmlRequest xmlReq = BillAvenueDtos.BillPayXmlRequest.builder()
                .fetchRequestId(effectiveRequestId)
                .billerId(resolvedBillerId)
                .customerMobile(request.getMobileNumber().trim())
                .amountPaise(paise)
                .billAmountPaise(billerRespPaise)
                .billDate(billDate)
                .billNumber(billNumber)
                .dueDate(dueDate)
                .billPeriod(billPeriod)
                .customerName(customerName)
                .additionalInfo(addnlInfo)
                .inputParams(inputs)
                .clientTxnId(merchantRefNo)
                .paymentMode(mode)
                .remitterName(remitterName)
                .remarks("Received")
                .paymentAccountInfo(paymentAccountInfo)
                .clientIp(sanitizedIp)
                .build();

        BillAvenueDtos.BillPayResponse payResp;
        try {
            payResp = billAvenueClient.payBillXml(xmlReq);
        } catch (BillAvenueTimeoutException te) {
            log.warn("BillAvenue timeout for merchantRef: {}. Keeping transaction PENDING.", merchantRefNo, te);
            txn.setStatus(TransactionStatus.PENDING);
            txnRepository.save(txn);

            bbpsTxn.setStatus("PENDING");
            bbpsTxn.setProviderMessage("Transaction processing at provider. Reconciling status.");
            bbpsTransactionRepository.save(bbpsTxn);

            WalletDtos.WalletBalanceResponse bal = walletService.getBalance(userId.toString());
            return BbpsDtos.RechargeResponse.builder()
                    .success(false)
                    .transactionId(bbpsTxn.getId().toString())
                    .merchantRefNo(merchantRefNo)
                    .status("PENDING")
                    .amount(request.getAmount())
                    .mobileNumber(request.getMobileNumber())
                    .billerName(billerName)
                    .circle(request.getCircle())
                    .message("Recharge is processing at provider network. Status will update shortly.")
                    .walletBalance(bal.balance())
                    .createdAt(bbpsTxn.getCreatedAt())
                    .build();
        } catch (Exception ex) {
            log.error("Unexpected exception calling BillAvenue. Performing safe refund. Ref: {}", merchantRefNo, ex);
            handleFailureAndRefund(userId, txn, bbpsTxn, request.getAmount(), "Provider communication error: " + ex.getMessage(), clientIp);
            WalletDtos.WalletBalanceResponse bal = walletService.getBalance(userId.toString());
            return BbpsDtos.RechargeResponse.builder()
                    .success(false)
                    .transactionId(bbpsTxn.getId().toString())
                    .merchantRefNo(merchantRefNo)
                    .status("FAILED")
                    .amount(request.getAmount())
                    .mobileNumber(request.getMobileNumber())
                    .billerName(billerName)
                    .circle(request.getCircle())
                    .message("Recharge failed: " + ex.getMessage() + ". Amount has been refunded to your wallet.")
                    .walletBalance(bal.balance())
                    .createdAt(bbpsTxn.getCreatedAt())
                    .build();
        }

        // 9. Process Provider Outcome
        if (payResp != null && payResp.isSuccess()) {
            log.info("BillAvenue recharge SUCCESS. TxnRefId: {}, ApprovalRef: {}",
                    payResp.getTxnRefId(), payResp.getApprovalRefNumber());

            txn.setStatus(TransactionStatus.SUCCESS);
            txn.setProviderRef(payResp.getTxnRefId());
            txnRepository.save(txn);

            bbpsTxn.setStatus("SUCCESS");
            bbpsTxn.setProviderTxnId(payResp.getTxnRefId());
            bbpsTxn.setApprovalRefNo(payResp.getApprovalRefNumber());
            bbpsTxn.setProviderResponseCode(payResp.getResponseCode());
            bbpsTxn.setProviderMessage("Recharge completed successfully");
            WalletDtos.WalletBalanceResponse bal = walletService.getBalance(userId.toString());
            return BbpsDtos.RechargeResponse.builder()
                    .success(true)
                    .transactionId(bbpsTxn.getId().toString())
                    .merchantRefNo(merchantRefNo)
                    .providerTxnId(payResp.getTxnRefId())
                    .approvalRefNo(payResp.getApprovalRefNumber())
                    .status("SUCCESS")
                    .amount(request.getAmount())
                    .mobileNumber(request.getMobileNumber())
                    .billerName(billerName)
                    .circle(request.getCircle())
                    .message("Mobile recharge successful!")
                    .walletBalance(bal.balance())
                    .createdAt(bbpsTxn.getCreatedAt())
                    .build();
        } else {
            String errReason = payResp != null ? payResp.getErrorMessage() : "Provider rejected recharge request";
            log.warn("BillAvenue recharge failed. Code: {}, Reason: {}. Issuing refund.",
                    payResp != null ? payResp.getResponseCode() : "NULL", errReason);

            handleFailureAndRefund(userId, txn, bbpsTxn, request.getAmount(), errReason, clientIp);

            WalletDtos.WalletBalanceResponse bal = walletService.getBalance(userId.toString());
            return BbpsDtos.RechargeResponse.builder()
                    .success(false)
                    .transactionId(bbpsTxn.getId().toString())
                    .merchantRefNo(merchantRefNo)
                    .status("FAILED")
                    .amount(request.getAmount())
                    .mobileNumber(request.getMobileNumber())
                    .billerName(billerName)
                    .circle(request.getCircle())
                    .message(errReason + ". Amount has been refunded to your wallet.")
                    .walletBalance(bal.balance())
                    .createdAt(bbpsTxn.getCreatedAt())
                    .build();
        }
    }

    private void handleFailureAndRefund(UUID userId, Txn txn, BbpsTransaction bbpsTxn, BigDecimal amount, String reason, String clientIp) {
        txn.setStatus(TransactionStatus.FAILED);
        txnRepository.save(txn);

        bbpsTxn.setStatus("FAILED");
        bbpsTxn.setProviderMessage(reason);
        bbpsTxn.setCompletedAt(Instant.now());

        // Idempotent refund via WalletService
        String refundRef = txn.getId().toString() + "-refund";
        try {
            refundSpendableWallet(
                    userId,
                    amount,
                    "BBPS Recharge Failed Refund - " + bbpsTxn.getMerchantRefNo(),
                    txn.getId().toString(),
                    WalletTransactionContext.REVERSAL,
                    "BBPS",
                    clientIp != null ? clientIp : "127.0.0.1",
                    refundRef
            );
            bbpsTxn.setWalletRefundRef(refundRef);
            bbpsTxn.setStatus("REFUNDED");
        } catch (Exception re) {
            log.error("CRITICAL: Failed to issue wallet refund for transaction {}. RefundRef: {}", txn.getId(), refundRef, re);
        }
        bbpsTransactionRepository.save(bbpsTxn);
    }

    @Override
    public BbpsDtos.RechargeResponse checkStatus(UUID userId, String txnId) {
        BbpsTransaction bbpsTxn = findUserBbpsTxn(userId, txnId);
        WalletDtos.WalletBalanceResponse bal = walletService.getBalance(userId.toString());

        return BbpsDtos.RechargeResponse.builder()
                .success("SUCCESS".equals(bbpsTxn.getStatus()))
                .transactionId(bbpsTxn.getId().toString())
                .merchantRefNo(bbpsTxn.getMerchantRefNo())
                .providerTxnId(bbpsTxn.getProviderTxnId())
                .approvalRefNo(bbpsTxn.getApprovalRefNo())
                .status(bbpsTxn.getStatus())
                .amount(bbpsTxn.getAmount())
                .mobileNumber(bbpsTxn.getMobileNumber())
                .billerName(bbpsTxn.getBillerName())
                .circle(bbpsTxn.getCircle())
                .message(bbpsTxn.getProviderMessage())
                .walletBalance(bal.balance())
                .createdAt(bbpsTxn.getCreatedAt())
                .build();
    }

    @Override
    @Transactional
    public BbpsDtos.RechargeResponse reconcile(UUID userId, String txnId) {
        BbpsTransaction bbpsTxn = findUserBbpsTxn(userId, txnId);

        // If already terminal, return
        if ("SUCCESS".equals(bbpsTxn.getStatus()) || "REFUNDED".equals(bbpsTxn.getStatus())) {
            return checkStatus(userId, txnId);
        }

        log.info("Reconciling BBPS transaction {} with provider", txnId);
        String trackValue = bbpsTxn.getProviderTxnId() != null && !bbpsTxn.getProviderTxnId().isBlank()
                ? bbpsTxn.getProviderTxnId()
                : bbpsTxn.getRequestId();
        String trackType = bbpsTxn.getProviderTxnId() != null && !bbpsTxn.getProviderTxnId().isBlank()
                ? "TRANS_REF_ID"
                : "REQUEST_ID";

        BillAvenueDtos.TransactionStatusResponse statusResp = billAvenueClient.checkTransactionStatus(trackType, trackValue);

        if (statusResp != null && statusResp.getTxnList() != null && !statusResp.getTxnList().isEmpty()) {
            BillAvenueDtos.TxnStatusItem item = statusResp.getTxnList().get(0);
            String providerStatus = item.getTxnStatus();
            log.info("Provider returned status: {} for bbpsTxn: {}", providerStatus, txnId);

            Txn txn = bbpsTxn.getTxn();

            if ("SUCCESS".equalsIgnoreCase(providerStatus)) {
                if (txn != null) {
                    txn.setStatus(TransactionStatus.SUCCESS);
                    txn.setProviderRef(item.getTxnReferenceId());
                    txnRepository.save(txn);
                }
                bbpsTxn.setStatus("SUCCESS");
                bbpsTxn.setProviderTxnId(item.getTxnReferenceId());
                bbpsTxn.setApprovalRefNo(item.getApprovalRefNumber());
                bbpsTxn.setProviderMessage("Recharge confirmed successful by provider status reconciliation");
                bbpsTxn.setCompletedAt(Instant.now());
                bbpsTxn = bbpsTransactionRepository.save(bbpsTxn);
                try { commissionService.processBbpsCommission(bbpsTxn); } catch (Exception ce) { log.error("Reconciliation BBPS commission error for txn {}: {}", bbpsTxn.getMerchantRefNo(), ce.getMessage(), ce); }
            } else if ("FAILURE".equalsIgnoreCase(providerStatus) || "FAILED".equalsIgnoreCase(providerStatus)) {
                if (txn != null) {
                    txn.setStatus(TransactionStatus.FAILED);
                    txnRepository.save(txn);
                }
                handleFailureAndRefund(userId, txn, bbpsTxn, bbpsTxn.getAmount(), "Recharge confirmed failed by provider", "127.0.0.1");
            }
        }

        return checkStatus(userId, txnId);
    }

    @Override
    public List<BbpsDtos.ElectricityBillerInfo> getElectricityBillers(String state) {
        return electricityBillerRegistry.getAllBillers(state);
    }

    @Override
    public BbpsDtos.BillFetchResult fetchElectricityBill(UUID userId, BbpsDtos.ElectricityFetchRequest request, String clientIp) {
        User user = userRepository.findById(userId)
                .orElseThrow(() -> new IllegalArgumentException("User not found"));

        boolean isServiceEnabled = userServiceRepository.findByUserIdAndServiceType(userId, ServiceType.BBPS)
                .map(UserService::getIsEnabled)
                .orElse(true);

        if (!isServiceEnabled) {
            log.warn("BBPS service disabled for user: {}", userId);
            throw new IllegalStateException("BBPS service is disabled for your account by administrator");
        }

        if (request.getCustomerMobile() == null || !request.getCustomerMobile().matches("^[6-9]\\d{9}$")) {
            throw new IllegalArgumentException("Valid 10-digit Indian mobile number starting with 6-9 is required");
        }

        BbpsDtos.ElectricityBillerInfo biller = electricityBillerRegistry.findById(request.getBillerId())
                .orElseThrow(() -> new IllegalArgumentException("Unknown or unmapped electricity biller: " + request.getBillerId()));

        // Validate dynamic customer parameters
        electricityBillerRegistry.validateCustomerParams(biller, request.getCustomerParams());

        // Prepare BillAvenue Input Params
        List<BillAvenueDtos.InputParam> inputs = new ArrayList<>();
        if (request.getCustomerParams() != null) {
            for (Map.Entry<String, String> entry : request.getCustomerParams().entrySet()) {
                if (entry.getValue() != null && !entry.getValue().isBlank()) {
                    inputs.add(BillAvenueDtos.InputParam.builder()
                            .paramName(entry.getKey().trim())
                            .paramValue(entry.getValue().trim())
                            .build());
                }
            }
        }

        String sanitizedIp = (clientIp != null && clientIp.matches("^\\d{1,3}\\.\\d{1,3}\\.\\d{1,3}\\.\\d{1,3}$"))
                ? clientIp : "103.108.7.127";

        try {
            BillAvenueDtos.BillFetchResponse fetchResp = billAvenueClient.fetchBill(
                    biller.getBillerId(),
                    inputs,
                    request.getCustomerMobile().trim(),
                    sanitizedIp
            );
            if (fetchResp != null && fetchResp.getFetchRequestId() != null && !fetchResp.getFetchRequestId().isBlank()) {
                fetchCache.put(fetchResp.getFetchRequestId().trim(), fetchResp);
            }

            boolean isNoBillDue = fetchResp != null && (fetchResp.isNoBillDue() || (fetchResp.isSuccess() && fetchResp.getBillAmountPaise() == 0));

            if (fetchResp != null && (fetchResp.isSuccess() || isNoBillDue)) {
                BigDecimal billAmt = isNoBillDue
                        ? BigDecimal.ZERO
                        : BigDecimal.valueOf(fetchResp.getBillAmountPaise()).divide(BigDecimal.valueOf(100), 2, RoundingMode.HALF_UP);

                List<BbpsDtos.InfoItemDto> addnl = new ArrayList<>();
                if (fetchResp.getAdditionalInfo() != null) {
                    for (BillAvenueDtos.InfoItem item : fetchResp.getAdditionalInfo()) {
                        addnl.add(new BbpsDtos.InfoItemDto(item.getInfoName(), item.getInfoValue()));
                    }
                }

                String custName = (fetchResp.getCustomerName() != null && !fetchResp.getCustomerName().isBlank() && !"NA".equalsIgnoreCase(fetchResp.getCustomerName().trim()))
                        ? fetchResp.getCustomerName().trim()
                        : null;

                if (custName == null || custName.isBlank()) {
                    if (request.getCustomerParams() != null) {
                        for (Map.Entry<String, String> entry : request.getCustomerParams().entrySet()) {
                            if (entry.getKey() != null && entry.getValue() != null && !entry.getValue().isBlank()) {
                                String k = entry.getKey().trim().toLowerCase();
                                if (k.contains("name") && !k.contains("number") && !k.contains("id") && !k.contains("unit")) {
                                    custName = entry.getValue().trim();
                                    break;
                                }
                            }
                        }
                    }
                }

                if (custName == null || custName.isBlank()) {
                    custName = "Electricity Consumer";
                }

                String primaryConsumer = electricityBillerRegistry.extractPrimaryConsumerNumber(request.getCustomerParams());

                String message = isNoBillDue
                        ? "Payment received for the billing period - no bill due"
                        : "Bill fetched successfully";

                return BbpsDtos.BillFetchResult.builder()
                        .success(true)
                        .noBillDue(isNoBillDue)
                        .fetchRequestId(fetchResp.getFetchRequestId())
                        .billerId(biller.getBillerId())
                        .billerName(biller.getBillerName())
                        .consumerNumber(primaryConsumer)
                        .billAmount(billAmt)
                        .customerName(custName)
                        .billNumber(fetchResp.getBillNumber())
                        .billDate(fetchResp.getBillDate())
                        .dueDate(fetchResp.getDueDate())
                        .billPeriod(fetchResp.getBillPeriod())
                        .customerParams(request.getCustomerParams())
                        .additionalInfo(addnl)
                        .message(message)
                        .build();
            } else {
                String errMsg = fetchResp != null ? fetchResp.getErrorMessage() : "Provider rejected bill fetch";
                return BbpsDtos.BillFetchResult.builder()
                        .success(false)
                        .noBillDue(false)
                        .billerId(biller.getBillerId())
                        .billerName(biller.getBillerName())
                        .customerParams(request.getCustomerParams())
                        .message(errMsg)
                        .errorCode(fetchResp != null ? fetchResp.getResponseCode() : "500")
                        .build();
            }
        } catch (Exception e) {
            log.error("Exception fetching electricity bill for biller {}: {}", biller.getBillerId(), e.getMessage());
            return BbpsDtos.BillFetchResult.builder()
                    .success(false)
                    .billerId(biller.getBillerId())
                    .billerName(biller.getBillerName())
                    .customerParams(request.getCustomerParams())
                    .message("Failed to fetch bill from provider: " + e.getMessage())
                    .errorCode("500")
                    .build();
        }
    }

    @Override
    @Transactional
    public BbpsDtos.ElectricityPayResponse payElectricityBill(UUID userId, BbpsDtos.ElectricityPayRequest request, String clientIp) {
        User user = userRepository.findById(userId)
                .orElseThrow(() -> new IllegalArgumentException("User not found"));

        // 1. Verify service permission in user_services
        boolean isServiceEnabled = userServiceRepository.findByUserIdAndServiceType(userId, ServiceType.BBPS)
                .map(UserService::getIsEnabled)
                .orElse(true);

        if (!isServiceEnabled) {
            log.warn("BBPS service disabled for user: {}", userId);
            throw new IllegalStateException("BBPS service is disabled for your account by administrator");
        }

        // 2. Validate input
        if (request.getCustomerMobile() == null || !request.getCustomerMobile().matches("^[6-9]\\d{9}$")) {
            throw new IllegalArgumentException("Valid 10-digit Indian mobile number starting with 6-9 is required");
        }
        if (request.getAmount() == null || request.getAmount().compareTo(BigDecimal.ZERO) <= 0) {
            throw new IllegalArgumentException("Bill payment amount must be greater than zero");
        }

        BbpsDtos.ElectricityBillerInfo biller = electricityBillerRegistry.findById(request.getBillerId())
                .orElseThrow(() -> new IllegalArgumentException("Unknown electricity biller: " + request.getBillerId()));

        electricityBillerRegistry.validateCustomerParams(biller, request.getCustomerParams());

        long paise = request.getAmount().multiply(BigDecimal.valueOf(100)).longValue();

        boolean isPrepaidMeter = "PREPAID".equalsIgnoreCase(request.getMeterType())
                || "Prepaid Meter".equalsIgnoreCase(biller.getCategory())
                || (biller.isPrepaidMeterSupported() && "PREPAID".equalsIgnoreCase(request.getMeterType()));

        // Calculate CCF1 fee per BillAvenue spec (Pages 71-75):
        // Only if biller has configured interchangeFeeCCF1 (flatFee and/or percentFee)
        // CCF1 = (Payment Amount * percentFee / 100) + flatFee
        // GST = CCF1 * 18 / 100
        // Total CCF1 (in paise) = floor(CCF1 + GST)
        long ccf1Paise = 0L;
        if (isPrepaidMeter) {
            double percentFee = (biller.getCcf1Percent() != null) ? biller.getCcf1Percent() : 0.0;
            long flatFeePaise = (biller.getCcf1FlatFeePaise() != null) ? biller.getCcf1FlatFeePaise() : 0L;

            if (percentFee > 0.0 || flatFeePaise > 0L) {
                double rawCcf1 = ((double) paise * percentFee / 100.0) + (double) flatFeePaise;
                double gst = rawCcf1 * 0.18;
                ccf1Paise = (long) Math.floor(rawCcf1 + gst);
            }
        }

        BigDecimal ccf1FeeRupees = BigDecimal.valueOf(ccf1Paise).divide(BigDecimal.valueOf(100), 2, RoundingMode.HALF_UP);
        BigDecimal convenienceFee = isPrepaidMeter
                ? ccf1FeeRupees
                : (request.getConvenienceFee() != null && request.getConvenienceFee().compareTo(BigDecimal.ZERO) > 0 ? request.getConvenienceFee() : BigDecimal.ZERO);
        BigDecimal totalPayable = request.getAmount().add(convenienceFee);

        // 3. Server-enforced Idempotency check
        String idempotencyKey = request.getIdempotencyKey();
        if (idempotencyKey == null || idempotencyKey.isBlank()) {
            idempotencyKey = "BBPS-ELEC-" + UUID.randomUUID();
        }

        Optional<BbpsTransaction> existingOpt = bbpsTransactionRepository.findByIdempotencyKey(idempotencyKey);
        if (existingOpt.isPresent()) {
            BbpsTransaction existing = existingOpt.get();
            log.info("Idempotent request duplicate detected for electricity payment key: {}. Returning existing status: {}",
                    idempotencyKey, existing.getStatus());

            WalletDtos.WalletBalanceResponse currentBal = walletService.getBalance(userId.toString());
            return BbpsDtos.ElectricityPayResponse.builder()
                    .success("SUCCESS".equals(existing.getStatus()))
                    .transactionId(existing.getId().toString())
                    .merchantRefNo(existing.getMerchantRefNo())
                    .providerTxnId(existing.getProviderTxnId())
                    .approvalRefNo(existing.getApprovalRefNo())
                    .status(existing.getStatus())
                    .amount(existing.getAmount())
                    .convenienceFee(existing.getConvenienceFee())
                    .ccf1Fee(ccf1FeeRupees)
                    .totalAmount(existing.getAmount().add(existing.getConvenienceFee() != null ? existing.getConvenienceFee() : BigDecimal.ZERO))
                    .meterType(isPrepaidMeter ? "PREPAID" : "POSTPAID")
                    .consumerNumber(existing.getConsumerNumber())
                    .customerName(existing.getCustomerName())
                    .customerMobile(existing.getMobileNumber())
                    .billerId(existing.getBillerId())
                    .billerName(existing.getBillerName())
                    .billNumber(existing.getBillNumber())
                    .dueDate(existing.getDueDate())
                    .message(existing.getProviderMessage() != null ? existing.getProviderMessage() : "Existing transaction returned")
                    .walletBalance(currentBal.balance())
                    .createdAt(existing.getCreatedAt())
                    .build();
        }

        // 4. Authoritative backend wallet balance enforcement
        BigDecimal availableBalance = getAvailableSpendableBalance(userId);
        if (availableBalance.compareTo(totalPayable) < 0) {
            log.warn("Insufficient wallet balance for user {}. Required: {}, Available: {}",
                    userId, totalPayable, availableBalance);
            throw new IllegalStateException("Insufficient wallet balance. Available: ₹" + availableBalance + ", Required: ₹" + totalPayable);
        }

        // 5. Generate unique references and build inputs
        String primaryConsumerNumber = electricityBillerRegistry.extractPrimaryConsumerNumber(request.getCustomerParams());
        String merchantRefNo = "BBPSEL" + System.currentTimeMillis() + UUID.randomUUID().toString().replaceAll("-", "").substring(0, 6).toUpperCase();

        String sanitizedIp = (clientIp != null && clientIp.matches("^\\d{1,3}\\.\\d{1,3}\\.\\d{1,3}\\.\\d{1,3}$"))
                ? clientIp : "103.108.7.127";

        List<BillAvenueDtos.InputParam> inputs = new ArrayList<>();
        if (request.getCustomerParams() != null) {
            for (Map.Entry<String, String> entry : request.getCustomerParams().entrySet()) {
                if (entry.getValue() != null && !entry.getValue().isBlank()) {
                    inputs.add(BillAvenueDtos.InputParam.builder()
                            .paramName(entry.getKey().trim())
                            .paramValue(entry.getValue().trim())
                            .build());
                }
            }
        }

        String effectiveRequestId = (request.getFetchRequestId() != null && !request.getFetchRequestId().isBlank())
                ? request.getFetchRequestId().trim()
                : null;

        String customerName = (request.getCustomerName() != null && !request.getCustomerName().isBlank() && !"NA".equalsIgnoreCase(request.getCustomerName().trim()))
                ? request.getCustomerName().trim()
                : null;

        String effectiveBillDate = (request.getBillDate() != null && !request.getBillDate().isBlank() && !"N/A".equalsIgnoreCase(request.getBillDate().trim()))
                ? request.getBillDate().trim()
                : null;

        String effectiveDueDate = (request.getDueDate() != null && !request.getDueDate().isBlank() && !"N/A".equalsIgnoreCase(request.getDueDate().trim()))
                ? request.getDueDate().trim()
                : null;

        String effectiveBillNumber = (request.getBillNumber() != null && !request.getBillNumber().isBlank() && !"N/A".equalsIgnoreCase(request.getBillNumber().trim()))
                ? request.getBillNumber().trim()
                : null;

        String effectiveBillPeriod = (request.getBillPeriod() != null && !request.getBillPeriod().isBlank() && !"N/A".equalsIgnoreCase(request.getBillPeriod().trim()))
                ? request.getBillPeriod().trim()
                : null;

        List<BillAvenueDtos.InfoItem> addnlItems = new ArrayList<>();
        if (request.getAdditionalInfo() != null) {
            for (BbpsDtos.InfoItemDto dto : request.getAdditionalInfo()) {
                addnlItems.add(new BillAvenueDtos.InfoItem(dto.getInfoName(), dto.getInfoValue()));
            }
        }

        String rawBillerResponseXml = null;
        String rawAdditionalInfoXml = null;

        if (effectiveRequestId != null) {
            BillAvenueDtos.BillFetchResponse cached = fetchCache.get(effectiveRequestId);
            if (cached != null) {
                if (cached.getRawBillerResponseXml() != null) {
                    rawBillerResponseXml = cached.getRawBillerResponseXml();
                }
                if (cached.getRawAdditionalInfoXml() != null) {
                    rawAdditionalInfoXml = cached.getRawAdditionalInfoXml();
                }
                if (cached.getAdditionalInfo() != null && !cached.getAdditionalInfo().isEmpty() && addnlItems.isEmpty()) {
                    addnlItems.addAll(cached.getAdditionalInfo());
                }
                if (customerName == null && cached.getCustomerName() != null && !cached.getCustomerName().isBlank()) {
                    customerName = cached.getCustomerName().trim();
                }
            }
        }

        // If fetchRequestId is not present but the biller requires or supports bill fetch:
        // Automatically perform a pre-payment bill fetch with BillAvenue to establish the CU fetch session (resolves E210 & E211).
        if (effectiveRequestId == null && !"NOT_SUPPORTED".equalsIgnoreCase(biller.getBillerFetchRequirement())) {
            log.info("Biller {} requires/supports fetch. Performing pre-payment bill fetch for consumer: {}",
                    biller.getBillerId(), primaryConsumerNumber);
            try {
                BillAvenueDtos.BillFetchResponse autoFetch = billAvenueClient.fetchBill(
                        biller.getBillerId(),
                        inputs,
                        request.getCustomerMobile().trim(),
                        sanitizedIp
                );
                if (autoFetch != null && autoFetch.getFetchRequestId() != null && !autoFetch.getFetchRequestId().isBlank()) {
                    effectiveRequestId = autoFetch.getFetchRequestId().trim();
                    fetchCache.put(effectiveRequestId, autoFetch);

                    if (autoFetch.getRawBillerResponseXml() != null && !autoFetch.getRawBillerResponseXml().isBlank()) {
                        rawBillerResponseXml = autoFetch.getRawBillerResponseXml().trim();
                    }
                    if (autoFetch.getRawAdditionalInfoXml() != null && !autoFetch.getRawAdditionalInfoXml().isBlank()) {
                        rawAdditionalInfoXml = autoFetch.getRawAdditionalInfoXml().trim();
                    }

                    // Prioritize real customer name returned by the electricity board over dummy defaults
                    if (autoFetch.getCustomerName() != null && !autoFetch.getCustomerName().isBlank()
                            && !"NA".equalsIgnoreCase(autoFetch.getCustomerName().trim())
                            && !"Prepaid Meter Consumer".equalsIgnoreCase(autoFetch.getCustomerName().trim())
                            && !"Electricity Consumer".equalsIgnoreCase(autoFetch.getCustomerName().trim())) {
                        customerName = autoFetch.getCustomerName().trim();
                    }
                    if (autoFetch.getBillNumber() != null && !autoFetch.getBillNumber().isBlank()) {
                        effectiveBillNumber = autoFetch.getBillNumber().trim();
                    }
                    if (autoFetch.getBillDate() != null && !autoFetch.getBillDate().isBlank()) {
                        effectiveBillDate = autoFetch.getBillDate().trim();
                    }
                    if (autoFetch.getDueDate() != null && !autoFetch.getDueDate().isBlank()) {
                        effectiveDueDate = autoFetch.getDueDate().trim();
                    }
                    if (autoFetch.getBillPeriod() != null && !autoFetch.getBillPeriod().isBlank()) {
                        effectiveBillPeriod = autoFetch.getBillPeriod().trim();
                    }
                    if (autoFetch.getAdditionalInfo() != null && !autoFetch.getAdditionalInfo().isEmpty()) {
                        addnlItems = new ArrayList<>(autoFetch.getAdditionalInfo());
                    }
                    log.info("Pre-payment fetch established CU session with fetchRequestId: {}, customer: {}, hasRawBillerResp: {}",
                            effectiveRequestId, customerName, (rawBillerResponseXml != null));
                } else {
                    log.warn("Pre-payment fetch did not return fetchRequestId for biller {}: {}",
                            biller.getBillerId(), autoFetch != null ? autoFetch.getResponseReason() : "null");
                }
            } catch (Exception fe) {
                log.warn("Pre-payment fetch exception for biller {}: {}", biller.getBillerId(), fe.getMessage());
            }
        }

        boolean hasFetchSession = (effectiveRequestId != null && !effectiveRequestId.isBlank());
        if (effectiveRequestId == null) {
            effectiveRequestId = BillAvenueCryptoUtil.generateRequestId();
        }
        String quickPayFlag = hasFetchSession ? "N" : "Y";

        if (customerName == null || customerName.isBlank()) {
            customerName = isPrepaidMeter ? "Prepaid Meter Consumer" : "Electricity Consumer";
        }
        if (effectiveBillDate == null || effectiveBillDate.isBlank()) {
            effectiveBillDate = LocalDate.now().format(DateTimeFormatter.ISO_LOCAL_DATE);
        }
        if (effectiveDueDate == null || effectiveDueDate.isBlank()) {
            effectiveDueDate = effectiveBillDate;
        }
        if (effectiveBillNumber == null || effectiveBillNumber.isBlank()) {
            effectiveBillNumber = merchantRefNo;
        }
        if (effectiveBillPeriod == null || effectiveBillPeriod.isBlank()) {
            effectiveBillPeriod = "NA";
        }

        String customerParamsJson = null;
        try {
            customerParamsJson = objectMapper.writeValueAsString(request.getCustomerParams());
        } catch (Exception ignored) {}

        String additionalInfoJson = null;
        try {
            if (!addnlItems.isEmpty()) {
                additionalInfoJson = objectMapper.writeValueAsString(addnlItems);
            }
        } catch (Exception ignored) {}

        // 6. Persist Core Txn and BbpsTransaction in INITIATED state
        Txn txn = new Txn();
        txn.setUser(user);
        txn.setAmount(totalPayable);
        txn.setServiceType(isPrepaidMeter ? "BBPS_ELECTRICITY_PREPAID" : "BBPS_ELECTRICITY");
        txn.setStatus(TransactionStatus.INITIATED);
        txn.setIdempotencyKey(idempotencyKey);
        txn = txnRepository.save(txn);

        BbpsTransaction bbpsTxn = new BbpsTransaction();
        bbpsTxn.setUser(user);
        bbpsTxn.setTxn(txn);
        bbpsTxn.setIdempotencyKey(idempotencyKey);
        bbpsTxn.setRequestId(effectiveRequestId);
        bbpsTxn.setMerchantRefNo(merchantRefNo);
        bbpsTxn.setCategory("Electricity");
        bbpsTxn.setBillerId(biller.getBillerId());
        bbpsTxn.setBillerName(biller.getBillerName());
        bbpsTxn.setCircle(biller.getState());
        bbpsTxn.setMobileNumber(request.getCustomerMobile().trim());
        bbpsTxn.setConsumerNumber(primaryConsumerNumber);
        bbpsTxn.setCustomerName(customerName);
        bbpsTxn.setBillNumber(effectiveBillNumber);
        bbpsTxn.setBillDate(effectiveBillDate);
        bbpsTxn.setDueDate(effectiveDueDate);
        bbpsTxn.setBillPeriod(effectiveBillPeriod);
        bbpsTxn.setConvenienceFee(convenienceFee);
        bbpsTxn.setCustomerParams(customerParamsJson);
        bbpsTxn.setAdditionalInfo(additionalInfoJson);
        bbpsTxn.setFetchRequestId(request.getFetchRequestId());
        bbpsTxn.setAmount(request.getAmount());
        bbpsTxn.setStatus("INITIATED");
        bbpsTxn = bbpsTransactionRepository.save(bbpsTxn);

        // 7. Atomically debit wallet using ledger-safe service debit
        String debitRef = txn.getId().toString();
        try {
            String debitDesc = isPrepaidMeter
                    ? "BBPS Prepaid Meter Recharge - " + biller.getBillerName() + " (" + primaryConsumerNumber + ")"
                    : "BBPS Electricity Bill - " + biller.getBillerName() + " (" + primaryConsumerNumber + ")";
            debitSpendableWallet(
                    userId,
                    totalPayable,
                    debitDesc,
                    WalletTransactionContext.BBPS_PAYMENT,
                    "BBPS",
                    clientIp != null ? clientIp : "127.0.0.1",
                    debitRef
            );
            bbpsTxn.setWalletDebitRef(debitRef);
            bbpsTxn = bbpsTransactionRepository.save(bbpsTxn);
        } catch (Exception e) {
            log.error("Failed to debit wallet for BBPS electricity payment. MerchantRef: {}", merchantRefNo, e);
            txn.setStatus(TransactionStatus.FAILED);
            txnRepository.save(txn);

            bbpsTxn.setStatus("FAILED");
            bbpsTxn.setProviderMessage("Wallet debit failed: " + e.getMessage());
            bbpsTransactionRepository.save(bbpsTxn);

            throw new IllegalStateException("Wallet debit failed: " + e.getMessage());
        }

        // 8. Submit provider request to BillAvenue
        long convFeePaise = convenienceFee.multiply(BigDecimal.valueOf(100)).longValue();

        String mode = billAvenueClient.getPaymentMode();
        if (mode == null || mode.isBlank()) mode = "Cash";
        String initChannel = billAvenueClient.getInitChannel();
        if (initChannel == null || initChannel.isBlank()) initChannel = "AGT";

        String paymentAccountInfo;
        String senderMobile = (user.getMobile() != null && !user.getMobile().isBlank())
                ? user.getMobile().trim() : request.getCustomerMobile().trim();

        if ("Cash".equalsIgnoreCase(mode)) {
            initChannel = "AGT";
            mode = "Cash";
            paymentAccountInfo = "Cash Payment";
        } else if ("Wallet".equalsIgnoreCase(mode)) {
            initChannel = "INT";
            paymentAccountInfo = "Paytm|" + senderMobile;
        } else if ("UPI".equalsIgnoreCase(mode)) {
            initChannel = "INT";
            paymentAccountInfo = senderMobile.contains("@") ? senderMobile : (senderMobile + "@upi");
        } else {
            mode = "Cash";
            initChannel = "AGT";
            paymentAccountInfo = "Cash Payment";
        }

        String remitterName = (user.getFullName() != null && !user.getFullName().isBlank()) ? user.getFullName().trim() : "Rupiksha Retailer";

        // For prepaid meter recharges, billerAdhoc is true; for postpaid bill fetch, false
        String billerAdhocVal = isPrepaidMeter ? "true" : "false";

        BillAvenueDtos.BillPayXmlRequest xmlReq = BillAvenueDtos.BillPayXmlRequest.builder()
                .fetchRequestId(effectiveRequestId)
                .billerId(biller.getBillerId())
                .customerMobile(request.getCustomerMobile().trim())
                .amountPaise(paise)
                .billAmountPaise(paise)
                .billDate(effectiveBillDate)
                .billNumber(effectiveBillNumber)
                .dueDate(effectiveDueDate)
                .billPeriod(effectiveBillPeriod)
                .customerName(customerName)
                .additionalInfo(addnlItems.isEmpty() ? null : addnlItems)
                .inputParams(inputs)
                .clientTxnId(merchantRefNo)
                .paymentMode(mode)
                .remitterName(remitterName)
                .remarks("Received")
                .paymentAccountInfo(paymentAccountInfo)
                .clientIp(sanitizedIp)
                .billerAdhoc(billerAdhocVal)
                .quickPay(quickPayFlag)
                .custConvFeePaise(convFeePaise)
                .ccf1Paise(ccf1Paise)
                .rawBillerResponseXml(rawBillerResponseXml)
                .rawAdditionalInfoXml(rawAdditionalInfoXml)
                .build();

        BillAvenueDtos.BillPayResponse payResp;
        try {
            payResp = billAvenueClient.payBillXml(xmlReq);
        } catch (BillAvenueTimeoutException te) {
            log.warn("BillAvenue timeout for electricity payment ref: {}. Keeping transaction PENDING.", merchantRefNo, te);
            txn.setStatus(TransactionStatus.PENDING);
            txnRepository.save(txn);

            bbpsTxn.setStatus("PENDING");
            bbpsTxn.setProviderMessage("Transaction processing at provider. Reconciling status.");
            bbpsTransactionRepository.save(bbpsTxn);

            WalletDtos.WalletBalanceResponse bal = walletService.getBalance(userId.toString());
            return BbpsDtos.ElectricityPayResponse.builder()
                    .success(false)
                    .transactionId(bbpsTxn.getId().toString())
                    .merchantRefNo(merchantRefNo)
                    .status("PENDING")
                    .amount(request.getAmount())
                    .convenienceFee(convenienceFee)
                    .totalAmount(totalPayable)
                    .consumerNumber(primaryConsumerNumber)
                    .customerName(customerName)
                    .customerMobile(request.getCustomerMobile())
                    .billerId(biller.getBillerId())
                    .billerName(biller.getBillerName())
                    .billNumber(request.getBillNumber())
                    .dueDate(request.getDueDate())
                    .message("Bill payment is processing at electricity board. Status will update shortly.")
                    .walletBalance(bal.balance())
                    .createdAt(bbpsTxn.getCreatedAt())
                    .build();
        } catch (Exception ex) {
            log.error("Unexpected exception calling BillAvenue for electricity payment. Performing safe refund. Ref: {}", merchantRefNo, ex);
            handleFailureAndRefund(userId, txn, bbpsTxn, totalPayable, "Provider communication error: " + ex.getMessage(), clientIp);
            WalletDtos.WalletBalanceResponse bal = walletService.getBalance(userId.toString());
            return BbpsDtos.ElectricityPayResponse.builder()
                    .success(false)
                    .transactionId(bbpsTxn.getId().toString())
                    .merchantRefNo(merchantRefNo)
                    .status("FAILED")
                    .amount(request.getAmount())
                    .convenienceFee(convenienceFee)
                    .totalAmount(totalPayable)
                    .consumerNumber(primaryConsumerNumber)
                    .customerName(customerName)
                    .customerMobile(request.getCustomerMobile())
                    .billerId(biller.getBillerId())
                    .billerName(biller.getBillerName())
                    .billNumber(request.getBillNumber())
                    .dueDate(request.getDueDate())
                    .message("Bill payment failed: " + ex.getMessage() + ". Amount has been refunded to your wallet.")
                    .walletBalance(bal.balance())
                    .createdAt(bbpsTxn.getCreatedAt())
                    .build();
        }

        // 9. Process Provider Outcome
        if (payResp != null && payResp.isSuccess()) {
            log.info("BillAvenue electricity payment SUCCESS. TxnRefId: {}, ApprovalRef: {}",
                    payResp.getTxnRefId(), payResp.getApprovalRefNumber());

            txn.setStatus(TransactionStatus.SUCCESS);
            txn.setProviderRef(payResp.getTxnRefId());
            txnRepository.save(txn);

            bbpsTxn.setStatus("SUCCESS");
            bbpsTxn.setProviderTxnId(payResp.getTxnRefId());
            bbpsTxn.setApprovalRefNo(payResp.getApprovalRefNumber());
            bbpsTxn.setProviderResponseCode(payResp.getResponseCode());
            bbpsTxn.setProviderMessage("Electricity bill payment completed successfully");
            bbpsTxn.setCompletedAt(Instant.now());
            bbpsTxn = bbpsTransactionRepository.save(bbpsTxn);

            // Trigger BBPS Electricity percentage commission
            try {
                commissionService.processBbpsCommission(bbpsTxn);
            } catch (Exception ce) {
                log.error("BBPS Electricity commission error for {}: {}", merchantRefNo, ce.getMessage(), ce);
            }
            WalletDtos.WalletBalanceResponse bal = walletService.getBalance(userId.toString());
            return BbpsDtos.ElectricityPayResponse.builder()
                    .success(true)
                    .transactionId(bbpsTxn.getId().toString())
                    .merchantRefNo(merchantRefNo)
                    .providerTxnId(payResp.getTxnRefId())
                    .approvalRefNo(payResp.getApprovalRefNumber())
                    .status("SUCCESS")
                    .amount(request.getAmount())
                    .convenienceFee(convenienceFee)
                    .ccf1Fee(ccf1FeeRupees)
                    .totalAmount(totalPayable)
                    .meterType(isPrepaidMeter ? "PREPAID" : "POSTPAID")
                    .consumerNumber(primaryConsumerNumber)
                    .customerName(customerName)
                    .customerMobile(request.getCustomerMobile())
                    .billerId(biller.getBillerId())
                    .billerName(biller.getBillerName())
                    .billNumber(request.getBillNumber())
                    .dueDate(request.getDueDate())
                    .message(isPrepaidMeter ? "Prepaid meter recharge completed successfully!" : "Electricity bill paid successfully!")
                    .walletBalance(bal.balance())
                    .createdAt(bbpsTxn.getCreatedAt())
                    .build();
        } else {
            String errReason = payResp != null ? payResp.getErrorMessage() : "Provider rejected bill payment";
            log.warn("BillAvenue electricity payment failed. Code: {}, Reason: {}. Issuing refund.",
                    payResp != null ? payResp.getResponseCode() : "NULL", errReason);

            handleFailureAndRefund(userId, txn, bbpsTxn, totalPayable, errReason, clientIp);

            WalletDtos.WalletBalanceResponse bal = walletService.getBalance(userId.toString());
            return BbpsDtos.ElectricityPayResponse.builder()
                    .success(false)
                    .transactionId(bbpsTxn.getId().toString())
                    .merchantRefNo(merchantRefNo)
                    .status("FAILED")
                    .amount(request.getAmount())
                    .convenienceFee(convenienceFee)
                    .ccf1Fee(ccf1FeeRupees)
                    .totalAmount(totalPayable)
                    .meterType(isPrepaidMeter ? "PREPAID" : "POSTPAID")
                    .consumerNumber(primaryConsumerNumber)
                    .customerName(customerName)
                    .customerMobile(request.getCustomerMobile())
                    .billerId(biller.getBillerId())
                    .billerName(biller.getBillerName())
                    .billNumber(request.getBillNumber())
                    .dueDate(request.getDueDate())
                    .message(errReason + ". Amount has been refunded to your wallet.")
                    .walletBalance(bal.balance())
                    .createdAt(bbpsTxn.getCreatedAt())
                    .build();
        }
    }

    @Override
    public List<BbpsDtos.LoanBillerInfo> getLoanBillers(String search) {
        return loanBillerRegistry.getAllBillers(search);
    }

    @Override
    public BbpsDtos.BillFetchResult fetchLoanBill(UUID userId, BbpsDtos.LoanFetchRequest request, String clientIp) {
        User user = userRepository.findById(userId)
                .orElseThrow(() -> new IllegalArgumentException("User not found"));

        boolean isServiceEnabled = userServiceRepository.findByUserIdAndServiceType(userId, ServiceType.BBPS)
                .map(UserService::getIsEnabled)
                .orElse(true);

        if (!isServiceEnabled) {
            log.warn("BBPS service disabled for user: {}", userId);
            throw new IllegalStateException("BBPS service is disabled for your account by administrator");
        }

        if (request.getCustomerMobile() == null || !request.getCustomerMobile().matches("^[6-9]\\d{9}$")) {
            throw new IllegalArgumentException("Valid 10-digit Indian mobile number starting with 6-9 is required");
        }

        BbpsDtos.LoanBillerInfo biller = loanBillerRegistry.findById(request.getBillerId())
                .orElseThrow(() -> new IllegalArgumentException("Unknown or unmapped loan biller: " + request.getBillerId()));

        // Validate dynamic customer parameters
        loanBillerRegistry.validateCustomerParams(biller, request.getCustomerParams());

        String sanitizedIp = (clientIp != null && clientIp.matches("^\\d{1,3}\\.\\d{1,3}\\.\\d{1,3}\\.\\d{1,3}$"))
                ? clientIp : "103.108.7.127";

        String primaryLoanAccount = loanBillerRegistry.extractPrimaryLoanAccountNumber(request.getCustomerParams());

        // Prepare BillAvenue Input Params mapped to biller schema
        List<BillAvenueDtos.InputParam> inputs = buildLoanInputParams(biller, request.getCustomerParams(), request.getCustomerMobile());

        // If biller fetch requirement is NOT_SUPPORTED, check if bill validation is supported
        if ("NOT_SUPPORTED".equalsIgnoreCase(biller.getBillerFetchRequirement())) {
            if (!"NOT_SUPPORTED".equalsIgnoreCase(biller.getSupportBillValidation())) {
                try {
                    BillAvenueDtos.BillValidationResponse valResp = billAvenueClient.validateBillXml(biller.getBillerId(), inputs);
                    if (valResp != null && valResp.isSuccess()) {
                        List<BbpsDtos.InfoItemDto> addnl = new ArrayList<>();
                        if (valResp.getAdditionalInfo() != null) {
                            for (BillAvenueDtos.InfoItem item : valResp.getAdditionalInfo()) {
                                addnl.add(new BbpsDtos.InfoItemDto(item.getInfoName(), item.getInfoValue()));
                            }
                        }
                        return BbpsDtos.BillFetchResult.builder()
                                .success(true)
                                .noBillDue(false)
                                .fetchRequestId(BillAvenueCryptoUtil.generateRequestId())
                                .billerId(biller.getBillerId())
                                .billerName(biller.getBillerName())
                                .consumerNumber(primaryLoanAccount)
                                .billAmount(null) // Payment-only biller without pre-fetched bill amount
                                .customerName("Loan Borrower")
                                .customerParams(request.getCustomerParams())
                                .additionalInfo(addnl)
                                .message("Loan account verified successfully with lender")
                                .build();
                    } else {
                        String errMsg = valResp != null ? valResp.getErrorMessage() : "Loan account validation failed";
                        return BbpsDtos.BillFetchResult.builder()
                                .success(false)
                                .noBillDue(false)
                                .billerId(biller.getBillerId())
                                .billerName(biller.getBillerName())
                                .customerParams(request.getCustomerParams())
                                .message(errMsg)
                                .errorCode(valResp != null ? valResp.getResponseCode() : "500")
                                .build();
                    }
                } catch (Exception ve) {
                    log.error("Exception validating loan bill for biller {}: {}", biller.getBillerId(), ve.getMessage());
                    return BbpsDtos.BillFetchResult.builder()
                            .success(false)
                            .billerId(biller.getBillerId())
                            .billerName(biller.getBillerName())
                            .customerParams(request.getCustomerParams())
                            .message("Failed to validate loan account: " + ve.getMessage())
                            .errorCode("500")
                            .build();
                }
            } else {
                return BbpsDtos.BillFetchResult.builder()
                        .success(true)
                        .noBillDue(false)
                        .fetchRequestId(BillAvenueCryptoUtil.generateRequestId())
                        .billerId(biller.getBillerId())
                        .billerName(biller.getBillerName())
                        .consumerNumber(primaryLoanAccount)
                        .billAmount(null)
                        .customerName("Loan Borrower")
                        .customerParams(request.getCustomerParams())
                        .message("Biller does not support bill fetch. Enter repayment amount to proceed.")
                        .build();
            }
        }

        try {
            BillAvenueDtos.BillFetchResponse fetchResp = null;
            List<String> candidateIds = loanBillerRegistry.getBillerCandidateIds(biller.getBillerId());
            String activeBillerId = biller.getBillerId();

            for (String candidateId : candidateIds) {
                try {
                    fetchResp = billAvenueClient.fetchBill(
                            candidateId,
                            inputs,
                            request.getCustomerMobile().trim(),
                            sanitizedIp
                    );

                    // Check for invalid biller ID (E133)
                    if (fetchResp != null && isE133Error(fetchResp)) {
                        log.warn("Candidate billerId {} returned E133 for {}. Attempting fallback if available.", candidateId, biller.getBillerName());
                        continue;
                    }

                    // Check for input parameter mismatch (E135)
                    if (fetchResp != null && isE135Error(fetchResp)) {
                        log.warn("Candidate billerId {} returned E135 for {}. Resolving parameter schema via MDM / parameter variations.", candidateId, biller.getBillerName());

                        // 1. Try Biller Info MDM API per Section 4.1 of BillAvenue doc
                        try {
                            BillAvenueDtos.BillerInfoResponse mdm = billAvenueClient.fetchBillerInfo(candidateId);
                            if (mdm != null && mdm.isSuccess() && mdm.getInputParams() != null && !mdm.getInputParams().isEmpty()) {
                                loanBillerRegistry.updateFromMdm(candidateId, mdm);
                                biller = loanBillerRegistry.findById(candidateId).orElse(biller);
                                List<BillAvenueDtos.InputParam> mdmInputs = buildLoanInputParams(biller, request.getCustomerParams(), request.getCustomerMobile());
                                BillAvenueDtos.BillFetchResponse mdmResp = billAvenueClient.fetchBill(
                                        candidateId,
                                        mdmInputs,
                                        request.getCustomerMobile().trim(),
                                        sanitizedIp
                                );
                                if (mdmResp != null && !isE135Error(mdmResp)) {
                                    fetchResp = mdmResp;
                                    inputs = mdmInputs;
                                    activeBillerId = candidateId;
                                    break;
                                }
                            }
                        } catch (Exception mdmEx) {
                            log.warn("Biller Info MDM lookup failed for {}: {}", candidateId, mdmEx.getMessage());
                        }

                        // 2. Try candidate parameter name variations (Loan ID, Loan Account Number, LAN, etc.)
                        List<List<BillAvenueDtos.InputParam>> variations = generateLoanParameterVariations(primaryLoanAccount, request.getCustomerMobile().trim());
                        for (List<BillAvenueDtos.InputParam> altInputs : variations) {
                            try {
                                BillAvenueDtos.BillFetchResponse altResp = billAvenueClient.fetchBill(
                                        candidateId,
                                        altInputs,
                                        request.getCustomerMobile().trim(),
                                        sanitizedIp
                                );
                                if (altResp != null && !isE135Error(altResp)) {
                                    fetchResp = altResp;
                                    inputs = altInputs;
                                    loanBillerRegistry.updateWorkingInputParams(candidateId, altInputs);
                                    activeBillerId = candidateId;
                                    break;
                                }
                            } catch (Exception exVar) {
                                log.debug("Candidate input variation fetch error: {}", exVar.getMessage());
                            }
                        }
                    }

                    if (fetchResp != null && !isE133Error(fetchResp) && !isE135Error(fetchResp)) {
                        activeBillerId = candidateId;
                        break;
                    }
                } catch (Exception ex) {
                    log.warn("Candidate billerId {} fetch error: {}", candidateId, ex.getMessage());
                }
            }

            if (fetchResp != null && fetchResp.getFetchRequestId() != null && !fetchResp.getFetchRequestId().isBlank()) {
                fetchCache.put(fetchResp.getFetchRequestId().trim(), fetchResp);
            }

            boolean isNoBillDue = fetchResp != null && (fetchResp.isNoBillDue() || (fetchResp.isSuccess() && fetchResp.getBillAmountPaise() == 0));

            if (fetchResp != null && (fetchResp.isSuccess() || isNoBillDue)) {
                BigDecimal billAmt = isNoBillDue
                        ? BigDecimal.ZERO
                        : BigDecimal.valueOf(fetchResp.getBillAmountPaise()).divide(BigDecimal.valueOf(100), 2, RoundingMode.HALF_UP);

                List<BbpsDtos.InfoItemDto> addnl = new ArrayList<>();
                if (fetchResp.getAdditionalInfo() != null) {
                    for (BillAvenueDtos.InfoItem item : fetchResp.getAdditionalInfo()) {
                        addnl.add(new BbpsDtos.InfoItemDto(item.getInfoName(), item.getInfoValue()));
                    }
                }

                String custName = (fetchResp.getCustomerName() != null && !fetchResp.getCustomerName().isBlank() && !"NA".equalsIgnoreCase(fetchResp.getCustomerName().trim()))
                        ? fetchResp.getCustomerName().trim()
                        : null;

                if (custName == null || custName.isBlank()) {
                    if (request.getCustomerParams() != null) {
                        for (Map.Entry<String, String> entry : request.getCustomerParams().entrySet()) {
                            if (entry.getKey() != null && entry.getValue() != null && !entry.getValue().isBlank()) {
                                String k = entry.getKey().trim().toLowerCase();
                                if (k.contains("name") && !k.contains("number") && !k.contains("id") && !k.contains("unit") && !k.contains("account")) {
                                    custName = entry.getValue().trim();
                                    break;
                                }
                            }
                        }
                    }
                }

                if (custName == null || custName.isBlank()) {
                    custName = "Loan Borrower";
                }

                String message = isNoBillDue
                        ? "No pending EMI or loan dues for this account"
                        : "Loan bill details fetched successfully";

                return BbpsDtos.BillFetchResult.builder()
                        .success(true)
                        .noBillDue(isNoBillDue)
                        .fetchRequestId(fetchResp.getFetchRequestId())
                        .billerId(activeBillerId)
                        .billerName(biller.getBillerName())
                        .consumerNumber(primaryLoanAccount)
                        .billAmount(billAmt)
                        .customerName(custName)
                        .billNumber(fetchResp.getBillNumber())
                        .billDate(fetchResp.getBillDate())
                        .dueDate(fetchResp.getDueDate())
                        .billPeriod(fetchResp.getBillPeriod())
                        .customerParams(request.getCustomerParams())
                        .additionalInfo(addnl)
                        .message(message)
                        .build();
            } else {
                String errMsg = fetchResp != null ? fetchResp.getErrorMessage() : "Provider rejected loan bill fetch";
                return BbpsDtos.BillFetchResult.builder()
                        .success(false)
                        .noBillDue(false)
                        .billerId(activeBillerId)
                        .billerName(biller.getBillerName())
                        .customerParams(request.getCustomerParams())
                        .message(errMsg)
                        .errorCode(fetchResp != null ? fetchResp.getResponseCode() : "500")
                        .build();
            }
        } catch (Exception e) {
            log.error("Exception fetching loan bill for biller {}: {}", biller.getBillerId(), e.getMessage());
            return BbpsDtos.BillFetchResult.builder()
                    .success(false)
                    .billerId(biller.getBillerId())
                    .billerName(biller.getBillerName())
                    .customerParams(request.getCustomerParams())
                    .message("Failed to fetch loan details from provider: " + e.getMessage())
                    .errorCode("500")
                    .build();
        }
    }

    @Override
    @Transactional
    public BbpsDtos.LoanPayResponse payLoan(UUID userId, BbpsDtos.LoanPayRequest request, String clientIp) {
        User user = userRepository.findById(userId)
                .orElseThrow(() -> new IllegalArgumentException("User not found"));

        // 1. Verify service permission in user_services
        boolean isServiceEnabled = userServiceRepository.findByUserIdAndServiceType(userId, ServiceType.BBPS)
                .map(UserService::getIsEnabled)
                .orElse(true);

        if (!isServiceEnabled) {
            log.warn("BBPS service disabled for user: {}", userId);
            throw new IllegalStateException("BBPS service is disabled for your account by administrator");
        }

        // 2. Validate input
        if (request.getCustomerMobile() == null || !request.getCustomerMobile().matches("^[6-9]\\d{9}$")) {
            throw new IllegalArgumentException("Valid 10-digit Indian mobile number starting with 6-9 is required");
        }
        if (request.getAmount() == null || request.getAmount().compareTo(BigDecimal.ZERO) <= 0) {
            throw new IllegalArgumentException("Loan repayment amount must be greater than zero");
        }

        BbpsDtos.LoanBillerInfo biller = loanBillerRegistry.findById(request.getBillerId())
                .orElseThrow(() -> new IllegalArgumentException("Unknown loan biller: " + request.getBillerId()));

        loanBillerRegistry.validateCustomerParams(biller, request.getCustomerParams());

        BigDecimal convenienceFee = (request.getConvenienceFee() != null && request.getConvenienceFee().compareTo(BigDecimal.ZERO) > 0)
                ? request.getConvenienceFee()
                : BigDecimal.ZERO;
        BigDecimal totalPayable = request.getAmount().add(convenienceFee);

        // 3. Server-enforced Idempotency check
        String idempotencyKey = request.getIdempotencyKey();
        if (idempotencyKey == null || idempotencyKey.isBlank()) {
            idempotencyKey = "BBPS-LOAN-" + UUID.randomUUID();
        }

        Optional<BbpsTransaction> existingOpt = bbpsTransactionRepository.findByIdempotencyKey(idempotencyKey);
        if (existingOpt.isPresent()) {
            BbpsTransaction existing = existingOpt.get();
            log.info("Idempotent request duplicate detected for loan payment key: {}. Returning existing status: {}",
                    idempotencyKey, existing.getStatus());

            WalletDtos.WalletBalanceResponse currentBal = walletService.getBalance(userId.toString());
            return BbpsDtos.LoanPayResponse.builder()
                    .success("SUCCESS".equals(existing.getStatus()))
                    .transactionId(existing.getId().toString())
                    .merchantRefNo(existing.getMerchantRefNo())
                    .providerTxnId(existing.getProviderTxnId())
                    .approvalRefNo(existing.getApprovalRefNo())
                    .status(existing.getStatus())
                    .amount(existing.getAmount())
                    .convenienceFee(existing.getConvenienceFee())
                    .totalAmount(existing.getAmount().add(existing.getConvenienceFee() != null ? existing.getConvenienceFee() : BigDecimal.ZERO))
                    .loanAccountNumber(existing.getConsumerNumber())
                    .customerName(existing.getCustomerName())
                    .customerMobile(existing.getMobileNumber())
                    .billerId(existing.getBillerId())
                    .billerName(existing.getBillerName())
                    .billNumber(existing.getBillNumber())
                    .dueDate(existing.getDueDate())
                    .message(existing.getProviderMessage() != null ? existing.getProviderMessage() : "Existing transaction returned")
                    .walletBalance(currentBal.balance())
                    .createdAt(existing.getCreatedAt())
                    .build();
        }

        // 4. Authoritative backend wallet balance enforcement
        BigDecimal availableBalance = getAvailableSpendableBalance(userId);
        if (availableBalance.compareTo(totalPayable) < 0) {
            log.warn("Insufficient wallet balance for user {}. Required: {}, Available: {}",
                    userId, totalPayable, availableBalance);
            throw new IllegalStateException("Insufficient wallet balance. Available: ₹" + availableBalance + ", Required: ₹" + totalPayable);
        }

        // 5. Generate unique references and build inputs
        String primaryLoanAccount = loanBillerRegistry.extractPrimaryLoanAccountNumber(request.getCustomerParams());
        String merchantRefNo = "BBPSLN" + System.currentTimeMillis() + UUID.randomUUID().toString().replaceAll("-", "").substring(0, 6).toUpperCase();

        String sanitizedIp = (clientIp != null && clientIp.matches("^\\d{1,3}\\.\\d{1,3}\\.\\d{1,3}\\.\\d{1,3}$"))
                ? clientIp : "103.108.7.127";

        List<BillAvenueDtos.InputParam> inputs = buildLoanInputParams(biller, request.getCustomerParams(), request.getCustomerMobile());

        String effectiveRequestId = (request.getFetchRequestId() != null && !request.getFetchRequestId().isBlank())
                ? request.getFetchRequestId().trim()
                : null;

        String customerName = (request.getCustomerName() != null && !request.getCustomerName().isBlank() && !"NA".equalsIgnoreCase(request.getCustomerName().trim()))
                ? request.getCustomerName().trim()
                : null;

        String effectiveBillDate = (request.getBillDate() != null && !request.getBillDate().isBlank() && !"N/A".equalsIgnoreCase(request.getBillDate().trim()))
                ? request.getBillDate().trim()
                : null;

        String effectiveDueDate = (request.getDueDate() != null && !request.getDueDate().isBlank() && !"N/A".equalsIgnoreCase(request.getDueDate().trim()))
                ? request.getDueDate().trim()
                : null;

        String effectiveBillNumber = (request.getBillNumber() != null && !request.getBillNumber().isBlank() && !"N/A".equalsIgnoreCase(request.getBillNumber().trim()))
                ? request.getBillNumber().trim()
                : null;

        String effectiveBillPeriod = (request.getBillPeriod() != null && !request.getBillPeriod().isBlank() && !"N/A".equalsIgnoreCase(request.getBillPeriod().trim()))
                ? request.getBillPeriod().trim()
                : null;

        List<BillAvenueDtos.InfoItem> addnlItems = new ArrayList<>();
        if (request.getAdditionalInfo() != null) {
            for (BbpsDtos.InfoItemDto dto : request.getAdditionalInfo()) {
                addnlItems.add(new BillAvenueDtos.InfoItem(dto.getInfoName(), dto.getInfoValue()));
            }
        }

        String rawBillerResponseXml = null;
        String rawAdditionalInfoXml = null;

        if (effectiveRequestId != null) {
            BillAvenueDtos.BillFetchResponse cached = fetchCache.get(effectiveRequestId);
            if (cached != null) {
                if (cached.getRawBillerResponseXml() != null) {
                    String raw = cached.getRawBillerResponseXml();
                    // If billAmount is 0 (as in no-bill-due / adhoc), omit rawBillerResponseXml so BillAvenueClient sets positive billAmount equal to paise
                    if (!raw.contains("<billAmount>0</billAmount>") && !raw.contains("<billAmount>0.00</billAmount>")) {
                        rawBillerResponseXml = raw;
                    }
                }
                if (cached.getRawAdditionalInfoXml() != null) {
                    rawAdditionalInfoXml = cached.getRawAdditionalInfoXml();
                }
                if (cached.getAdditionalInfo() != null && !cached.getAdditionalInfo().isEmpty() && addnlItems.isEmpty()) {
                    addnlItems.addAll(cached.getAdditionalInfo());
                }
                if (customerName == null && cached.getCustomerName() != null && !cached.getCustomerName().isBlank()) {
                    customerName = cached.getCustomerName().trim();
                }
            }
        }

        // If fetchRequestId is not present but the biller requires or supports bill fetch:
        // Automatically perform a pre-payment bill fetch with BillAvenue to establish the CU fetch session
        if (effectiveRequestId == null && !"NOT_SUPPORTED".equalsIgnoreCase(biller.getBillerFetchRequirement())) {
            log.info("Loan biller {} requires/supports fetch. Performing pre-payment bill fetch for loan: {}",
                    biller.getBillerId(), primaryLoanAccount);
            try {
                BillAvenueDtos.BillFetchResponse autoFetch = billAvenueClient.fetchBill(
                        biller.getBillerId(),
                        inputs,
                        request.getCustomerMobile().trim(),
                        sanitizedIp
                );
                if (autoFetch != null && autoFetch.getFetchRequestId() != null && !autoFetch.getFetchRequestId().isBlank()) {
                    effectiveRequestId = autoFetch.getFetchRequestId().trim();
                    fetchCache.put(effectiveRequestId, autoFetch);

                    if (autoFetch.getRawBillerResponseXml() != null && !autoFetch.getRawBillerResponseXml().isBlank()) {
                        rawBillerResponseXml = autoFetch.getRawBillerResponseXml().trim();
                    }
                    if (autoFetch.getRawAdditionalInfoXml() != null && !autoFetch.getRawAdditionalInfoXml().isBlank()) {
                        rawAdditionalInfoXml = autoFetch.getRawAdditionalInfoXml().trim();
                    }

                    if (autoFetch.getCustomerName() != null && !autoFetch.getCustomerName().isBlank()
                            && !"NA".equalsIgnoreCase(autoFetch.getCustomerName().trim())
                            && !"Loan Borrower".equalsIgnoreCase(autoFetch.getCustomerName().trim())) {
                        customerName = autoFetch.getCustomerName().trim();
                    }
                    if (autoFetch.getBillNumber() != null && !autoFetch.getBillNumber().isBlank()) {
                        effectiveBillNumber = autoFetch.getBillNumber().trim();
                    }
                    if (autoFetch.getBillDate() != null && !autoFetch.getBillDate().isBlank()) {
                        effectiveBillDate = autoFetch.getBillDate().trim();
                    }
                    if (autoFetch.getDueDate() != null && !autoFetch.getDueDate().isBlank()) {
                        effectiveDueDate = autoFetch.getDueDate().trim();
                    }
                    if (autoFetch.getBillPeriod() != null && !autoFetch.getBillPeriod().isBlank()) {
                        effectiveBillPeriod = autoFetch.getBillPeriod().trim();
                    }
                    if (autoFetch.getAdditionalInfo() != null && !autoFetch.getAdditionalInfo().isEmpty()) {
                        addnlItems = new ArrayList<>(autoFetch.getAdditionalInfo());
                    }
                }
            } catch (Exception fe) {
                log.warn("Pre-payment loan fetch exception for biller {}: {}", biller.getBillerId(), fe.getMessage());
            }
        }

        boolean hasFetchSession = (effectiveRequestId != null && !effectiveRequestId.isBlank());
        if (effectiveRequestId == null) {
            effectiveRequestId = BillAvenueCryptoUtil.generateRequestId();
        }
        String quickPayFlag = hasFetchSession ? "N" : "Y";

        if (customerName == null || customerName.isBlank()) {
            customerName = "Loan Borrower";
        }
        if (effectiveBillDate == null || effectiveBillDate.isBlank()) {
            effectiveBillDate = LocalDate.now().format(DateTimeFormatter.ISO_LOCAL_DATE);
        }
        if (effectiveDueDate == null || effectiveDueDate.isBlank()) {
            effectiveDueDate = effectiveBillDate;
        }
        if (effectiveBillNumber == null || effectiveBillNumber.isBlank()) {
            effectiveBillNumber = merchantRefNo;
        }
        if (effectiveBillPeriod == null || effectiveBillPeriod.isBlank()) {
            effectiveBillPeriod = "NA";
        }

        String customerParamsJson = null;
        try {
            customerParamsJson = objectMapper.writeValueAsString(request.getCustomerParams());
        } catch (Exception ignored) {}

        String additionalInfoJson = null;
        try {
            if (!addnlItems.isEmpty()) {
                additionalInfoJson = objectMapper.writeValueAsString(addnlItems);
            }
        } catch (Exception ignored) {}

        // 6. Persist Core Txn and BbpsTransaction in INITIATED state
        Txn txn = new Txn();
        txn.setUser(user);
        txn.setAmount(totalPayable);
        txn.setServiceType("BBPS_LOAN_REPAYMENT");
        txn.setStatus(TransactionStatus.INITIATED);
        txn.setIdempotencyKey(idempotencyKey);
        txn = txnRepository.save(txn);

        BbpsTransaction bbpsTxn = new BbpsTransaction();
        bbpsTxn.setUser(user);
        bbpsTxn.setTxn(txn);
        bbpsTxn.setIdempotencyKey(idempotencyKey);
        bbpsTxn.setRequestId(effectiveRequestId);
        bbpsTxn.setMerchantRefNo(merchantRefNo);
        bbpsTxn.setCategory("Loan Repayment");
        bbpsTxn.setBillerId(biller.getBillerId());
        bbpsTxn.setBillerName(biller.getBillerName());
        bbpsTxn.setCircle("National");
        bbpsTxn.setMobileNumber(request.getCustomerMobile().trim());
        bbpsTxn.setConsumerNumber(primaryLoanAccount);
        bbpsTxn.setCustomerName(customerName);
        bbpsTxn.setLoanAccountNumber(primaryLoanAccount);
        bbpsTxn.setBorrowerName(customerName);
        bbpsTxn.setPaymentMode("Cash");
        bbpsTxn.setPaymentChannel("AGT");
        bbpsTxn.setBillNumber(effectiveBillNumber);
        bbpsTxn.setBillDate(effectiveBillDate);
        bbpsTxn.setDueDate(effectiveDueDate);
        bbpsTxn.setBillPeriod(effectiveBillPeriod);
        bbpsTxn.setConvenienceFee(convenienceFee);
        bbpsTxn.setCustomerParams(customerParamsJson);
        bbpsTxn.setAdditionalInfo(additionalInfoJson);
        bbpsTxn.setFetchRequestId(request.getFetchRequestId());
        bbpsTxn.setAmount(request.getAmount());
        bbpsTxn.setStatus("INITIATED");
        bbpsTxn = bbpsTransactionRepository.save(bbpsTxn);

        // 7. Atomically debit wallet using ledger-safe service debit
        String debitRef = txn.getId().toString();
        try {
            String debitDesc = "BBPS Loan Repayment - " + biller.getBillerName() + " (" + primaryLoanAccount + ")";
            debitSpendableWallet(
                    userId,
                    totalPayable,
                    debitDesc,
                    WalletTransactionContext.BBPS_PAYMENT,
                    "BBPS",
                    clientIp != null ? clientIp : "127.0.0.1",
                    debitRef
            );
            bbpsTxn.setWalletDebitRef(debitRef);
            bbpsTxn = bbpsTransactionRepository.save(bbpsTxn);
        } catch (Exception e) {
            log.error("Failed to debit wallet for BBPS loan repayment. MerchantRef: {}", merchantRefNo, e);
            txn.setStatus(TransactionStatus.FAILED);
            txnRepository.save(txn);

            bbpsTxn.setStatus("FAILED");
            bbpsTxn.setProviderMessage("Wallet debit failed: " + e.getMessage());
            bbpsTransactionRepository.save(bbpsTxn);

            throw new IllegalStateException("Wallet debit failed: " + e.getMessage());
        }

        // 8. Submit provider request to BillAvenue
        long paise = request.getAmount().multiply(BigDecimal.valueOf(100)).longValue();
        long convFeePaise = convenienceFee.multiply(BigDecimal.valueOf(100)).longValue();

        // Note: As per official BillAvenue documentation page 23:
        // "For Credit Card and Loan Repayment biller category, these payment modes are disabled: Credit Card, Wallet, Prepaid Card"
        // Therefore, for Loan Repayment the paymentMode is Cash (initChannel AGT, paymentAccountInfo "Cash Payment")
        String mode = "Cash";
        String initChannel = "AGT";
        String paymentAccountInfo = "Cash Payment";

        String remitterName = (user.getFullName() != null && !user.getFullName().isBlank()) ? user.getFullName().trim() : "Rupiksha Retailer";

        String billerAdhocVal = biller.isBillerAdhoc() ? "true" : (hasFetchSession ? "false" : "true");

        BillAvenueDtos.BillPayXmlRequest xmlReq = BillAvenueDtos.BillPayXmlRequest.builder()
                .fetchRequestId(effectiveRequestId)
                .billerId(biller.getBillerId())
                .customerMobile(request.getCustomerMobile().trim())
                .amountPaise(paise)
                .billAmountPaise(paise)
                .billDate(effectiveBillDate)
                .billNumber(effectiveBillNumber)
                .dueDate(effectiveDueDate)
                .billPeriod(effectiveBillPeriod)
                .customerName(customerName)
                .additionalInfo(addnlItems.isEmpty() ? null : addnlItems)
                .inputParams(inputs)
                .clientTxnId(merchantRefNo)
                .paymentMode(mode)
                .remitterName(remitterName)
                .remarks("Loan Repayment")
                .paymentAccountInfo(paymentAccountInfo)
                .clientIp(sanitizedIp)
                .billerAdhoc(billerAdhocVal)
                .quickPay(quickPayFlag)
                .custConvFeePaise(convFeePaise)
                .ccf1Paise(0L)
                .rawBillerResponseXml(rawBillerResponseXml)
                .rawAdditionalInfoXml(rawAdditionalInfoXml)
                .build();

        BillAvenueDtos.BillPayResponse payResp;
        try {
            payResp = billAvenueClient.payBillXml(xmlReq);
        } catch (BillAvenueTimeoutException te) {
            log.warn("BillAvenue timeout for loan payment ref: {}. Keeping transaction PENDING.", merchantRefNo, te);
            txn.setStatus(TransactionStatus.PENDING);
            txnRepository.save(txn);

            bbpsTxn.setStatus("PENDING");
            bbpsTxn.setProviderMessage("Transaction processing at provider. Reconciling status.");
            bbpsTransactionRepository.save(bbpsTxn);

            WalletDtos.WalletBalanceResponse bal = walletService.getBalance(userId.toString());
            return BbpsDtos.LoanPayResponse.builder()
                    .success(false)
                    .transactionId(bbpsTxn.getId().toString())
                    .merchantRefNo(merchantRefNo)
                    .status("PENDING")
                    .amount(request.getAmount())
                    .convenienceFee(convenienceFee)
                    .totalAmount(totalPayable)
                    .loanAccountNumber(primaryLoanAccount)
                    .customerName(customerName)
                    .customerMobile(request.getCustomerMobile())
                    .billerId(biller.getBillerId())
                    .billerName(biller.getBillerName())
                    .billNumber(request.getBillNumber())
                    .dueDate(request.getDueDate())
                    .message("Loan repayment is processing with lender. Status will update shortly.")
                    .walletBalance(bal.balance())
                    .createdAt(bbpsTxn.getCreatedAt())
                    .build();
        } catch (Exception ex) {
            log.error("Unexpected exception calling BillAvenue for loan payment. Performing safe refund. Ref: {}", merchantRefNo, ex);
            handleFailureAndRefund(userId, txn, bbpsTxn, totalPayable, "Provider communication error: " + ex.getMessage(), clientIp);
            WalletDtos.WalletBalanceResponse bal = walletService.getBalance(userId.toString());
            return BbpsDtos.LoanPayResponse.builder()
                    .success(false)
                    .transactionId(bbpsTxn.getId().toString())
                    .merchantRefNo(merchantRefNo)
                    .status("FAILED")
                    .amount(request.getAmount())
                    .convenienceFee(convenienceFee)
                    .totalAmount(totalPayable)
                    .loanAccountNumber(primaryLoanAccount)
                    .customerName(customerName)
                    .customerMobile(request.getCustomerMobile())
                    .billerId(biller.getBillerId())
                    .billerName(biller.getBillerName())
                    .billNumber(request.getBillNumber())
                    .dueDate(request.getDueDate())
                    .message("Loan repayment failed: " + ex.getMessage() + ". Amount has been refunded to your wallet.")
                    .walletBalance(bal.balance())
                    .createdAt(bbpsTxn.getCreatedAt())
                    .build();
        }

        // 9. Process Provider Outcome
        if (payResp != null && payResp.isSuccess()) {
            log.info("BillAvenue loan payment SUCCESS. TxnRefId: {}, ApprovalRef: {}",
                    payResp.getTxnRefId(), payResp.getApprovalRefNumber());

            txn.setStatus(TransactionStatus.SUCCESS);
            txn.setProviderRef(payResp.getTxnRefId());
            txnRepository.save(txn);

            bbpsTxn.setStatus("SUCCESS");
            bbpsTxn.setProviderTxnId(payResp.getTxnRefId());
            bbpsTxn.setApprovalRefNo(payResp.getApprovalRefNumber());
            bbpsTxn.setValidationRefNo(payResp.getApprovalRefNumber());
            bbpsTxn.setProviderResponseCode(payResp.getResponseCode());
            bbpsTxn.setProviderMessage("Loan repayment completed successfully");
            bbpsTxn.setCompletedAt(Instant.now());
            bbpsTxn = bbpsTransactionRepository.save(bbpsTxn);

            // Trigger BBPS Loan Repayment percentage commission
            try {
                commissionService.processBbpsCommission(bbpsTxn);
            } catch (Exception ce) {
                log.error("BBPS Loan Repayment commission error for {}: {}", merchantRefNo, ce.getMessage(), ce);
            }
            WalletDtos.WalletBalanceResponse bal = walletService.getBalance(userId.toString());
            return BbpsDtos.LoanPayResponse.builder()
                    .success(true)
                    .transactionId(bbpsTxn.getId().toString())
                    .merchantRefNo(merchantRefNo)
                    .providerTxnId(payResp.getTxnRefId())
                    .approvalRefNo(payResp.getApprovalRefNumber())
                    .status("SUCCESS")
                    .amount(request.getAmount())
                    .convenienceFee(convenienceFee)
                    .totalAmount(totalPayable)
                    .loanAccountNumber(primaryLoanAccount)
                    .customerName(customerName)
                    .customerMobile(request.getCustomerMobile())
                    .billerId(biller.getBillerId())
                    .billerName(biller.getBillerName())
                    .billNumber(request.getBillNumber())
                    .dueDate(request.getDueDate())
                    .message("Loan repayment completed successfully!")
                    .walletBalance(bal.balance())
                    .createdAt(bbpsTxn.getCreatedAt())
                    .build();
        } else {
            String errReason = payResp != null ? payResp.getErrorMessage() : "Provider rejected loan repayment";
            log.warn("BillAvenue loan payment failed. Code: {}, Reason: {}. Issuing refund.",
                    payResp != null ? payResp.getResponseCode() : "NULL", errReason);

            bbpsTxn.setComplianceCode(payResp != null ? payResp.getResponseCode() : "500");
            bbpsTxn.setComplianceReason(errReason);
            handleFailureAndRefund(userId, txn, bbpsTxn, totalPayable, errReason, clientIp);

            WalletDtos.WalletBalanceResponse bal = walletService.getBalance(userId.toString());
            return BbpsDtos.LoanPayResponse.builder()
                    .success(false)
                    .transactionId(bbpsTxn.getId().toString())
                    .merchantRefNo(merchantRefNo)
                    .status("FAILED")
                    .amount(request.getAmount())
                    .convenienceFee(convenienceFee)
                    .totalAmount(totalPayable)
                    .loanAccountNumber(primaryLoanAccount)
                    .customerName(customerName)
                    .customerMobile(request.getCustomerMobile())
                    .billerId(biller.getBillerId())
                    .billerName(biller.getBillerName())
                    .billNumber(request.getBillNumber())
                    .dueDate(request.getDueDate())
                    .message(errReason + ". Amount has been refunded to your wallet.")
                    .walletBalance(bal.balance())
                    .createdAt(bbpsTxn.getCreatedAt())
                    .build();
        }
    }

    @Override
    public List<BbpsDtos.CreditCardBillerInfo> getCreditCardBillers(String search) {
        return creditCardBillerRegistry.getAllBillers(search);
    }

    @Override
    public BbpsDtos.BillFetchResult fetchCreditCardBill(UUID userId, BbpsDtos.CreditCardFetchRequest request, String clientIp) {
        User user = userRepository.findById(userId)
                .orElseThrow(() -> new IllegalArgumentException("User not found"));

        boolean isServiceEnabled = userServiceRepository.findByUserIdAndServiceType(userId, ServiceType.BBPS)
                .map(UserService::getIsEnabled)
                .orElse(true);

        if (!isServiceEnabled) {
            log.warn("BBPS service disabled for user: {}", userId);
            throw new IllegalStateException("BBPS service is disabled for your account by administrator");
        }

        if (request.getCustomerMobile() == null || !request.getCustomerMobile().matches("^[6-9]\\d{9}$")) {
            throw new IllegalArgumentException("Valid 10-digit Indian mobile number starting with 6-9 is required");
        }

        BbpsDtos.CreditCardBillerInfo biller = creditCardBillerRegistry.findById(request.getBillerId())
                .orElseThrow(() -> new IllegalArgumentException("Unknown or unmapped credit card issuer: " + request.getBillerId()));

        // Sync with BillAvenue MDM Biller Info API if available (cached in-memory per 24h quota)
        try {
            BillAvenueDtos.BillerInfoResponse mdm = billAvenueClient.fetchBillerInfo(biller.getBillerId());
            if (mdm != null && mdm.isSuccess() && mdm.getInputParams() != null && !mdm.getInputParams().isEmpty()) {
                creditCardBillerRegistry.updateFromMdm(biller.getBillerId(), mdm);
                biller = creditCardBillerRegistry.findById(biller.getBillerId()).orElse(biller);
            }
        } catch (Exception mdmEx) {
            log.warn("MDM lookup error for credit card biller {}: {}", biller.getBillerId(), mdmEx.getMessage());
        }

        // Validate dynamic customer parameters (Card number length, format)
        creditCardBillerRegistry.validateCustomerParams(biller, request.getCustomerParams());

        String sanitizedIp = (clientIp != null && clientIp.matches("^\\d{1,3}\\.\\d{1,3}\\.\\d{1,3}\\.\\d{1,3}$"))
                ? clientIp : "103.108.7.127";

        String cardLastFour = creditCardBillerRegistry.extractCardLastFour(request.getCustomerParams());
        String rawCardDigits = creditCardBillerRegistry.extractRawCardDigits(request.getCustomerParams());
        String displayCardIdentifier = cardLastFour != null ? "•••• " + cardLastFour : request.getCustomerMobile();
        Map<String, String> safeCustomerParams = creditCardBillerRegistry.sanitizeCustomerParams(
                request.getCustomerParams(), request.getCustomerMobile());

        // Build BillAvenue Input Params mapped to biller schema
        List<BillAvenueDtos.InputParam> inputs = creditCardBillerRegistry.buildCreditCardInputParams(biller, request.getCustomerParams(), request.getCustomerMobile());

        String userEmail = (user.getEmail() != null && !user.getEmail().isBlank()) ? user.getEmail().trim() : "customer@rupiksha.in";

        try {
            // Per official BBPS doc (Pages 9, 31, 46): Credit Card requires MOB channel (AGT is N)
            BillAvenueDtos.BillFetchResponse fetchResp = billAvenueClient.fetchBill(
                    biller.getBillerId(),
                    inputs,
                    request.getCustomerMobile().trim(),
                    sanitizedIp,
                    "MOB",
                    userEmail
            );

            // Handle parameter mismatch (E135) with intelligent fallback across channels and schemas
            if (fetchResp != null && isE135Error(fetchResp)) {
                log.warn("Credit card billerId {} returned E135 for {}. Resolving parameter schema via MDM / parameter variations on MOB.",
                        biller.getBillerId(), biller.getBillerName());

                // 1. Try Biller Info MDM API per Section 4.1 of BillAvenue doc
                try {
                    BillAvenueDtos.BillerInfoResponse mdm = billAvenueClient.fetchBillerInfo(biller.getBillerId());
                    if (mdm != null && mdm.isSuccess() && mdm.getInputParams() != null && !mdm.getInputParams().isEmpty()) {
                        creditCardBillerRegistry.updateFromMdm(biller.getBillerId(), mdm);
                        biller = creditCardBillerRegistry.findById(biller.getBillerId()).orElse(biller);
                        List<BillAvenueDtos.InputParam> mdmInputs = creditCardBillerRegistry.buildCreditCardInputParams(biller, request.getCustomerParams(), request.getCustomerMobile());
                        BillAvenueDtos.BillFetchResponse mdmResp = billAvenueClient.fetchBill(
                                biller.getBillerId(),
                                mdmInputs,
                                request.getCustomerMobile().trim(),
                                sanitizedIp,
                                "MOB",
                                userEmail
                        );
                        if (mdmResp != null && !isE135Error(mdmResp)) {
                            fetchResp = mdmResp;
                            inputs = mdmInputs;
                            creditCardBillerRegistry.updateWorkingInputParams(biller.getBillerId(), mdmInputs);
                        }
                    }
                } catch (Exception mdmEx) {
                    log.warn("Biller Info MDM lookup failed for {}: {}", biller.getBillerId(), mdmEx.getMessage());
                }

                // 2. Candidate parameter variations on channel MOB
                if (fetchResp == null || isE135Error(fetchResp)) {
                    List<List<BillAvenueDtos.InputParam>> variations = generateCreditCardParameterVariations(
                            cardLastFour,
                            rawCardDigits,
                            request.getCustomerMobile().trim()
                    );

                    for (List<BillAvenueDtos.InputParam> altInputs : variations) {
                        try {
                            BillAvenueDtos.BillFetchResponse altResp = billAvenueClient.fetchBill(
                                    biller.getBillerId(),
                                    altInputs,
                                    request.getCustomerMobile().trim(),
                                    sanitizedIp,
                                    "MOB",
                                    userEmail
                            );
                            if (altResp != null && !isE135Error(altResp)) {
                                fetchResp = altResp;
                                inputs = altInputs;
                                creditCardBillerRegistry.updateWorkingInputParams(biller.getBillerId(), altInputs);
                                break;
                            }
                        } catch (Exception exVar) {
                            log.debug("Credit card MOB variation fetch error: {}", exVar.getMessage());
                        }
                    }

                    // 3. Fallback to channel INT if MOB still returns E135
                    if (fetchResp == null || isE135Error(fetchResp)) {
                        for (List<BillAvenueDtos.InputParam> altInputs : variations) {
                            try {
                                BillAvenueDtos.BillFetchResponse altResp = billAvenueClient.fetchBill(
                                        biller.getBillerId(),
                                        altInputs,
                                        request.getCustomerMobile().trim(),
                                        sanitizedIp,
                                        "INT",
                                        userEmail
                                );
                                if (altResp != null && !isE135Error(altResp)) {
                                    fetchResp = altResp;
                                    inputs = altInputs;
                                    creditCardBillerRegistry.updateWorkingInputParams(biller.getBillerId(), altInputs);
                                    break;
                                }
                            } catch (Exception exVar) {
                                log.debug("Credit card INT variation fetch error: {}", exVar.getMessage());
                            }
                        }
                    }

                    // 4. Fallback to channel AGT as last resort
                    if (fetchResp == null || isE135Error(fetchResp)) {
                        for (List<BillAvenueDtos.InputParam> altInputs : variations) {
                            try {
                                BillAvenueDtos.BillFetchResponse altResp = billAvenueClient.fetchBill(
                                        biller.getBillerId(),
                                        altInputs,
                                        request.getCustomerMobile().trim(),
                                        sanitizedIp,
                                        "AGT",
                                        userEmail
                                );
                                if (altResp != null && !isE135Error(altResp)) {
                                    fetchResp = altResp;
                                    inputs = altInputs;
                                    creditCardBillerRegistry.updateWorkingInputParams(biller.getBillerId(), altInputs);
                                    break;
                                }
                            } catch (Exception exVar) {
                                log.debug("Credit card AGT variation fetch error: {}", exVar.getMessage());
                            }
                        }
                    }
                }
            }

            if (fetchResp != null) {
                fetchResp.setInputParams(inputs);
                if (fetchResp.getFetchRequestId() != null && !fetchResp.getFetchRequestId().isBlank()) {
                    fetchCache.put(fetchResp.getFetchRequestId().trim(), fetchResp);
                }
            }

            boolean isNoBillDue = fetchResp != null && (fetchResp.isNoBillDue() || (fetchResp.isSuccess() && fetchResp.getBillAmountPaise() == 0));

            if (fetchResp != null && (fetchResp.isSuccess() || isNoBillDue)) {
                BigDecimal billAmt = isNoBillDue
                        ? BigDecimal.ZERO
                        : BigDecimal.valueOf(fetchResp.getBillAmountPaise()).divide(BigDecimal.valueOf(100), 2, RoundingMode.HALF_UP);

                List<BbpsDtos.InfoItemDto> addnl = new ArrayList<>();
                if (fetchResp.getAdditionalInfo() != null) {
                    for (BillAvenueDtos.InfoItem item : fetchResp.getAdditionalInfo()) {
                        addnl.add(new BbpsDtos.InfoItemDto(item.getInfoName(), item.getInfoValue()));
                    }
                }

                String custName = (fetchResp.getCustomerName() != null && !fetchResp.getCustomerName().isBlank() && !"NA".equalsIgnoreCase(fetchResp.getCustomerName().trim()))
                        ? fetchResp.getCustomerName().trim()
                        : "Credit Card Customer";

                String message = isNoBillDue
                        ? "No pending bill dues for this credit card"
                        : "Credit card bill fetched successfully";

                return BbpsDtos.BillFetchResult.builder()
                        .success(true)
                        .noBillDue(isNoBillDue)
                        .fetchRequestId(fetchResp.getFetchRequestId())
                        .billerId(biller.getBillerId())
                        .billerName(biller.getBillerName())
                        .consumerNumber(displayCardIdentifier)
                        .billAmount(billAmt)
                        .customerName(custName)
                        .billNumber(fetchResp.getBillNumber())
                        .billDate(fetchResp.getBillDate())
                        .dueDate(fetchResp.getDueDate())
                        .billPeriod(fetchResp.getBillPeriod())
                        .customerParams(safeCustomerParams)
                        .additionalInfo(addnl)
                        .message(message)
                        .build();
            } else {
                String errMsg = fetchResp != null ? fetchResp.getErrorMessage() : "Provider rejected credit card bill fetch";
                return BbpsDtos.BillFetchResult.builder()
                        .success(false)
                        .noBillDue(false)
                        .billerId(biller.getBillerId())
                        .billerName(biller.getBillerName())
                        .consumerNumber(displayCardIdentifier)
                        .customerParams(safeCustomerParams)
                        .message(errMsg)
                        .errorCode(fetchResp != null ? fetchResp.getResponseCode() : "500")
                        .build();
            }
        } catch (Exception e) {
            log.error("Exception fetching credit card bill for biller {}: {}", biller.getBillerId(), e.getMessage());
            return BbpsDtos.BillFetchResult.builder()
                    .success(false)
                    .billerId(biller.getBillerId())
                    .billerName(biller.getBillerName())
                    .consumerNumber(displayCardIdentifier)
                    .customerParams(safeCustomerParams)
                    .message("Failed to fetch credit card bill: " + e.getMessage())
                    .errorCode("500")
                    .build();
        }
    }

    @Override
    @Transactional
    public BbpsDtos.CreditCardPayResponse payCreditCardBill(UUID userId, BbpsDtos.CreditCardPayRequest request, String clientIp) {
        User user = userRepository.findById(userId)
                .orElseThrow(() -> new IllegalArgumentException("User not found"));

        // 1. Verify service permission in user_services
        boolean isServiceEnabled = userServiceRepository.findByUserIdAndServiceType(userId, ServiceType.BBPS)
                .map(UserService::getIsEnabled)
                .orElse(true);

        if (!isServiceEnabled) {
            log.warn("BBPS service disabled for user: {}", userId);
            throw new IllegalStateException("BBPS service is disabled for your account by administrator");
        }

        // 2. Validate input
        if (request.getCustomerMobile() == null || !request.getCustomerMobile().matches("^[6-9]\\d{9}$")) {
            throw new IllegalArgumentException("Valid 10-digit Indian mobile number starting with 6-9 is required");
        }
        if (request.getAmount() == null || request.getAmount().compareTo(BigDecimal.ONE) < 0) {
            throw new IllegalArgumentException("Credit card bill payment amount must be at least ₹1.00");
        }

        BbpsDtos.CreditCardBillerInfo biller = creditCardBillerRegistry.findById(request.getBillerId())
                .orElseThrow(() -> new IllegalArgumentException("Unknown credit card biller: " + request.getBillerId()));

        // Sync with BillAvenue MDM Biller Info API if available (cached in-memory per 24h quota)
        try {
            BillAvenueDtos.BillerInfoResponse mdm = billAvenueClient.fetchBillerInfo(biller.getBillerId());
            if (mdm != null && mdm.isSuccess() && mdm.getInputParams() != null && !mdm.getInputParams().isEmpty()) {
                creditCardBillerRegistry.updateFromMdm(biller.getBillerId(), mdm);
                biller = creditCardBillerRegistry.findById(biller.getBillerId()).orElse(biller);
            }
        } catch (Exception mdmEx) {
            log.warn("MDM lookup error for credit card biller {}: {}", biller.getBillerId(), mdmEx.getMessage());
        }

        creditCardBillerRegistry.validateCustomerParams(biller, request.getCustomerParams());

        BigDecimal convenienceFee = (request.getConvenienceFee() != null && request.getConvenienceFee().compareTo(BigDecimal.ZERO) > 0)
                ? request.getConvenienceFee()
                : BigDecimal.ZERO;
        BigDecimal totalPayable = request.getAmount().add(convenienceFee);

        // 3. Server-enforced Idempotency check
        String idempotencyKey = request.getIdempotencyKey();
        if (idempotencyKey == null || idempotencyKey.isBlank()) {
            idempotencyKey = "BBPS-CC-" + UUID.randomUUID();
        }

        Optional<BbpsTransaction> existingOpt = bbpsTransactionRepository.findByIdempotencyKey(idempotencyKey);
        if (existingOpt.isPresent()) {
            BbpsTransaction existing = existingOpt.get();
            log.info("Idempotent request duplicate detected for credit card payment key: {}. Returning existing status: {}",
                    idempotencyKey, existing.getStatus());

            WalletDtos.WalletBalanceResponse currentBal = walletService.getBalance(userId.toString());
            return BbpsDtos.CreditCardPayResponse.builder()
                    .success("SUCCESS".equals(existing.getStatus()))
                    .transactionId(existing.getId().toString())
                    .merchantRefNo(existing.getMerchantRefNo())
                    .providerTxnId(existing.getProviderTxnId())
                    .approvalRefNo(existing.getApprovalRefNo())
                    .status(existing.getStatus())
                    .amount(existing.getAmount())
                    .convenienceFee(existing.getConvenienceFee())
                    .totalAmount(existing.getAmount().add(existing.getConvenienceFee() != null ? existing.getConvenienceFee() : BigDecimal.ZERO))
                    .cardLastFour(existing.getCardLastFour())
                    .cardIssuer(existing.getCardIssuer())
                    .customerName(existing.getCustomerName())
                    .customerMobile(existing.getMobileNumber())
                    .billerId(existing.getBillerId())
                    .billerName(existing.getBillerName())
                    .billNumber(existing.getBillNumber())
                    .dueDate(existing.getDueDate())
                    .statementDate(existing.getStatementDate())
                    .minimumDue(existing.getMinimumDue())
                    .totalDue(existing.getTotalDue())
                    .message(existing.getProviderMessage() != null ? existing.getProviderMessage() : "Existing transaction returned")
                    .walletBalance(currentBal.balance())
                    .createdAt(existing.getCreatedAt())
                    .build();
        }

        // 4. Authoritative backend wallet balance enforcement
        BigDecimal availableBalance = getAvailableSpendableBalance(userId);
        if (availableBalance.compareTo(totalPayable) < 0) {
            log.warn("Insufficient wallet balance for user {}. Required: {}, Available: {}",
                    userId, totalPayable, availableBalance);
            throw new IllegalStateException("Insufficient wallet balance. Available: ₹" + availableBalance + ", Required: ₹" + totalPayable);
        }

        // 5. Generate unique references and build inputs
        String cardLastFour = creditCardBillerRegistry.extractCardLastFour(request.getCustomerParams());
        String displayCardIdentifier = cardLastFour != null ? "•••• " + cardLastFour : request.getCustomerMobile();
        String merchantRefNo = "BBPSCC" + System.currentTimeMillis() + UUID.randomUUID().toString().replaceAll("-", "").substring(0, 6).toUpperCase();

        String sanitizedIp = (clientIp != null && clientIp.matches("^\\d{1,3}\\.\\d{1,3}\\.\\d{1,3}\\.\\d{1,3}$"))
                ? clientIp : "103.108.7.127";

        List<BillAvenueDtos.InputParam> inputs = creditCardBillerRegistry.buildCreditCardInputParams(biller, request.getCustomerParams(), request.getCustomerMobile());

        String effectiveRequestId = (request.getFetchRequestId() != null && !request.getFetchRequestId().isBlank())
                ? request.getFetchRequestId().trim()
                : null;

        String customerName = (request.getCustomerName() != null && !request.getCustomerName().isBlank() && !"NA".equalsIgnoreCase(request.getCustomerName().trim()))
                ? request.getCustomerName().trim()
                : "Credit Card Customer";

        String effectiveBillDate = (request.getBillDate() != null && !request.getBillDate().isBlank() && !"N/A".equalsIgnoreCase(request.getBillDate().trim()))
                ? request.getBillDate().trim()
                : null;

        String effectiveDueDate = (request.getDueDate() != null && !request.getDueDate().isBlank() && !"N/A".equalsIgnoreCase(request.getDueDate().trim()))
                ? request.getDueDate().trim()
                : null;

        String effectiveBillNumber = (request.getBillNumber() != null && !request.getBillNumber().isBlank() && !"N/A".equalsIgnoreCase(request.getBillNumber().trim()))
                ? request.getBillNumber().trim()
                : null;

        String effectiveBillPeriod = (request.getBillPeriod() != null && !request.getBillPeriod().isBlank() && !"N/A".equalsIgnoreCase(request.getBillPeriod().trim()))
                ? request.getBillPeriod().trim()
                : "NA";

        String effectiveStatementDate = (request.getStatementDate() != null && !request.getStatementDate().isBlank())
                ? request.getStatementDate().trim()
                : null;

        List<BillAvenueDtos.InfoItem> addnlItems = new ArrayList<>();
        if (request.getAdditionalInfo() != null) {
            for (BbpsDtos.InfoItemDto dto : request.getAdditionalInfo()) {
                addnlItems.add(new BillAvenueDtos.InfoItem(dto.getInfoName(), dto.getInfoValue()));
            }
        }

        String rawBillerResponseXml = null;
        String rawAdditionalInfoXml = null;

        if (effectiveRequestId != null) {
            BillAvenueDtos.BillFetchResponse cached = fetchCache.get(effectiveRequestId);
            if (cached != null) {
                if (cached.getInputParams() != null && !cached.getInputParams().isEmpty()) {
                    inputs = cached.getInputParams();
                }
                if (cached.getRawBillerResponseXml() != null) {
                    String raw = cached.getRawBillerResponseXml();
                    if (!raw.contains("<billAmount>0</billAmount>") && !raw.contains("<billAmount>0.00</billAmount>")) {
                        rawBillerResponseXml = raw;
                    }
                }
                if (cached.getRawAdditionalInfoXml() != null) {
                    rawAdditionalInfoXml = cached.getRawAdditionalInfoXml();
                }
                if (cached.getAdditionalInfo() != null && !cached.getAdditionalInfo().isEmpty() && addnlItems.isEmpty()) {
                    addnlItems.addAll(cached.getAdditionalInfo());
                }
                if (customerName == null && cached.getCustomerName() != null && !cached.getCustomerName().isBlank()) {
                    customerName = cached.getCustomerName().trim();
                }
            }
        }

        // SECURITY: Mask card params before persisting JSON
        Map<String, String> safeCustomerParams = creditCardBillerRegistry.sanitizeCustomerParams(
                request.getCustomerParams(), request.getCustomerMobile());

        String customerParamsJson = null;
        try {
            customerParamsJson = objectMapper.writeValueAsString(safeCustomerParams);
        } catch (Exception ignored) {}

        String additionalInfoJson = null;
        try {
            if (!addnlItems.isEmpty()) {
                additionalInfoJson = objectMapper.writeValueAsString(addnlItems);
            }
        } catch (Exception ignored) {}

        // 6. Persist Core Txn and BbpsTransaction in INITIATED state
        Txn txn = new Txn();
        txn.setUser(user);
        txn.setAmount(totalPayable);
        txn.setServiceType("BBPS_CREDIT_CARD");
        txn.setStatus(TransactionStatus.INITIATED);
        txn.setIdempotencyKey(idempotencyKey);
        txn = txnRepository.save(txn);

        BbpsTransaction bbpsTxn = new BbpsTransaction();
        bbpsTxn.setUser(user);
        bbpsTxn.setTxn(txn);
        bbpsTxn.setIdempotencyKey(idempotencyKey);
        bbpsTxn.setRequestId(effectiveRequestId);
        bbpsTxn.setMerchantRefNo(merchantRefNo);
        bbpsTxn.setCategory("Credit Card");
        bbpsTxn.setBillerId(biller.getBillerId());
        bbpsTxn.setBillerName(biller.getBillerName());
        bbpsTxn.setCircle("National");
        bbpsTxn.setMobileNumber(request.getCustomerMobile().trim());
        bbpsTxn.setConsumerNumber(displayCardIdentifier);
        bbpsTxn.setCustomerName(customerName);
        bbpsTxn.setCardLastFour(cardLastFour);
        bbpsTxn.setCardIssuer(biller.getIssuer() != null ? biller.getIssuer() : biller.getBillerName());
        bbpsTxn.setMinimumDue(request.getMinimumDue() != null ? request.getMinimumDue() : BigDecimal.ZERO);
        bbpsTxn.setTotalDue(request.getTotalDue() != null ? request.getTotalDue() : BigDecimal.ZERO);
        bbpsTxn.setStatementDate(effectiveStatementDate);
        bbpsTxn.setPaymentMode("Cash");
        bbpsTxn.setPaymentChannel("MOB");
        bbpsTxn.setBillNumber(effectiveBillNumber);
        bbpsTxn.setBillDate(effectiveBillDate);
        bbpsTxn.setDueDate(effectiveDueDate);
        bbpsTxn.setBillPeriod(effectiveBillPeriod);
        bbpsTxn.setConvenienceFee(convenienceFee);
        bbpsTxn.setCustomerParams(customerParamsJson);
        bbpsTxn.setAdditionalInfo(additionalInfoJson);
        bbpsTxn.setFetchRequestId(request.getFetchRequestId());
        bbpsTxn.setAmount(request.getAmount());
        bbpsTxn.setStatus("INITIATED");
        bbpsTxn = bbpsTransactionRepository.save(bbpsTxn);

        // 7. Atomically debit wallet using ledger-safe service debit
        String debitRef = txn.getId().toString();
        try {
            String debitDesc = "BBPS Credit Card Bill - " + biller.getBillerName() + " (" + displayCardIdentifier + ")";
            debitSpendableWallet(
                    userId,
                    totalPayable,
                    debitDesc,
                    WalletTransactionContext.BBPS_PAYMENT,
                    "BBPS",
                    clientIp != null ? clientIp : "127.0.0.1",
                    debitRef
            );
            bbpsTxn.setWalletDebitRef(debitRef);
            bbpsTxn = bbpsTransactionRepository.save(bbpsTxn);
        } catch (Exception e) {
            log.error("Failed to debit wallet for BBPS credit card payment. MerchantRef: {}", merchantRefNo, e);
            txn.setStatus(TransactionStatus.FAILED);
            txnRepository.save(txn);

            bbpsTxn.setStatus("FAILED");
            bbpsTxn.setProviderMessage("Wallet debit failed: " + e.getMessage());
            bbpsTransactionRepository.save(bbpsTxn);

            throw new IllegalStateException("Wallet debit failed: " + e.getMessage());
        }

        // 8. Submit provider request to BillAvenue
        long paise = request.getAmount().multiply(BigDecimal.valueOf(100)).longValue();
        long convFeePaise = convenienceFee.multiply(BigDecimal.valueOf(100)).longValue();

        String mode = "Cash";
        String initChannel = "MOB";
        String paymentAccountInfo = "Cash Payment";
        String remitterName = (user.getFullName() != null && !user.getFullName().isBlank()) ? user.getFullName().trim() : "Rupiksha Retailer";
        String userEmail = (user.getEmail() != null && !user.getEmail().isBlank()) ? user.getEmail().trim() : "customer@rupiksha.in";

        BillAvenueDtos.BillPayXmlRequest xmlReq = BillAvenueDtos.BillPayXmlRequest.builder()
                .fetchRequestId(effectiveRequestId)
                .billerId(biller.getBillerId())
                .customerMobile(request.getCustomerMobile().trim())
                .customerEmail(userEmail)
                .initChannel(initChannel)
                .amountPaise(paise)
                .billAmountPaise(paise)
                .billDate(effectiveBillDate)
                .billNumber(effectiveBillNumber)
                .dueDate(effectiveDueDate)
                .billPeriod(effectiveBillPeriod)
                .customerName(customerName)
                .additionalInfo(addnlItems.isEmpty() ? null : addnlItems)
                .inputParams(inputs)
                .clientTxnId(merchantRefNo)
                .paymentMode(mode)
                .remitterName(remitterName)
                .remarks("Credit Card Bill Payment")
                .paymentAccountInfo(paymentAccountInfo)
                .clientIp(sanitizedIp)
                .billerAdhoc("false")
                .quickPay("0")
                .custConvFeePaise(convFeePaise)
                .ccf1Paise(0L)
                .rawBillerResponseXml(rawBillerResponseXml)
                .rawAdditionalInfoXml(rawAdditionalInfoXml)
                .build();

        BillAvenueDtos.BillPayResponse payResp;
        try {
            payResp = billAvenueClient.payBillXml(xmlReq);
        } catch (BillAvenueTimeoutException te) {
            log.warn("BillAvenue timeout for credit card payment ref: {}. Keeping transaction PENDING.", merchantRefNo, te);
            txn.setStatus(TransactionStatus.PENDING);
            txnRepository.save(txn);

            bbpsTxn.setStatus("PENDING");
            bbpsTxn.setProviderMessage("Transaction processing at issuer bank. Reconciling status.");
            bbpsTransactionRepository.save(bbpsTxn);

            WalletDtos.WalletBalanceResponse bal = walletService.getBalance(userId.toString());
            return BbpsDtos.CreditCardPayResponse.builder()
                    .success(false)
                    .transactionId(bbpsTxn.getId().toString())
                    .merchantRefNo(merchantRefNo)
                    .status("PENDING")
                    .amount(request.getAmount())
                    .convenienceFee(convenienceFee)
                    .totalAmount(totalPayable)
                    .cardLastFour(cardLastFour)
                    .cardIssuer(biller.getIssuer())
                    .customerName(customerName)
                    .customerMobile(request.getCustomerMobile())
                    .billerId(biller.getBillerId())
                    .billerName(biller.getBillerName())
                    .billNumber(request.getBillNumber())
                    .dueDate(request.getDueDate())
                    .statementDate(effectiveStatementDate)
                    .minimumDue(request.getMinimumDue())
                    .totalDue(request.getTotalDue())
                    .message("Credit card bill payment is processing with bank. Status will update shortly.")
                    .walletBalance(bal.balance())
                    .createdAt(bbpsTxn.getCreatedAt())
                    .build();
        } catch (Exception ex) {
            log.error("Unexpected exception calling BillAvenue for credit card payment. Performing safe refund. Ref: {}", merchantRefNo, ex);
            handleFailureAndRefund(userId, txn, bbpsTxn, totalPayable, "Provider communication error: " + ex.getMessage(), clientIp);
            WalletDtos.WalletBalanceResponse bal = walletService.getBalance(userId.toString());
            return BbpsDtos.CreditCardPayResponse.builder()
                    .success(false)
                    .transactionId(bbpsTxn.getId().toString())
                    .merchantRefNo(merchantRefNo)
                    .status("FAILED")
                    .amount(request.getAmount())
                    .convenienceFee(convenienceFee)
                    .totalAmount(totalPayable)
                    .cardLastFour(cardLastFour)
                    .cardIssuer(biller.getIssuer())
                    .customerName(customerName)
                    .customerMobile(request.getCustomerMobile())
                    .billerId(biller.getBillerId())
                    .billerName(biller.getBillerName())
                    .billNumber(request.getBillNumber())
                    .dueDate(request.getDueDate())
                    .statementDate(effectiveStatementDate)
                    .minimumDue(request.getMinimumDue())
                    .totalDue(request.getTotalDue())
                    .message("Credit card bill payment failed: " + ex.getMessage() + ". Amount has been refunded to your wallet.")
                    .walletBalance(bal.balance())
                    .createdAt(bbpsTxn.getCreatedAt())
                    .build();
        }

        // 9. Process Provider Outcome
        if (payResp != null && payResp.isSuccess()) {
            log.info("BillAvenue credit card payment SUCCESS. TxnRefId: {}, ApprovalRef: {}",
                    payResp.getTxnRefId(), payResp.getApprovalRefNumber());

            txn.setStatus(TransactionStatus.SUCCESS);
            txn.setProviderRef(payResp.getTxnRefId());
            txnRepository.save(txn);

            bbpsTxn.setStatus("SUCCESS");
            bbpsTxn.setProviderTxnId(payResp.getTxnRefId());
            bbpsTxn.setApprovalRefNo(payResp.getApprovalRefNumber());
            bbpsTxn.setValidationRefNo(payResp.getApprovalRefNumber());
            bbpsTxn.setProviderResponseCode(payResp.getResponseCode());
            bbpsTxn.setProviderMessage("Credit card bill payment completed successfully");
            WalletDtos.WalletBalanceResponse bal = walletService.getBalance(userId.toString());
            return BbpsDtos.CreditCardPayResponse.builder()
                    .success(true)
                    .transactionId(bbpsTxn.getId().toString())
                    .merchantRefNo(merchantRefNo)
                    .providerTxnId(payResp.getTxnRefId())
                    .approvalRefNo(payResp.getApprovalRefNumber())
                    .status("SUCCESS")
                    .amount(request.getAmount())
                    .convenienceFee(convenienceFee)
                    .totalAmount(totalPayable)
                    .cardLastFour(cardLastFour)
                    .cardIssuer(biller.getIssuer())
                    .customerName(customerName)
                    .customerMobile(request.getCustomerMobile())
                    .billerId(biller.getBillerId())
                    .billerName(biller.getBillerName())
                    .billNumber(request.getBillNumber())
                    .dueDate(request.getDueDate())
                    .statementDate(effectiveStatementDate)
                    .minimumDue(request.getMinimumDue())
                    .totalDue(request.getTotalDue())
                    .message("Credit card bill payment completed successfully!")
                    .walletBalance(bal.balance())
                    .createdAt(bbpsTxn.getCreatedAt())
                    .build();
        } else {
            String errReason = payResp != null ? payResp.getErrorMessage() : "Issuer bank rejected credit card bill payment";
            log.warn("BillAvenue credit card payment failed. Code: {}, Reason: {}. Issuing refund.",
                    payResp != null ? payResp.getResponseCode() : "NULL", errReason);

            bbpsTxn.setComplianceCode(payResp != null ? payResp.getResponseCode() : "500");
            bbpsTxn.setComplianceReason(errReason);
            handleFailureAndRefund(userId, txn, bbpsTxn, totalPayable, errReason, clientIp);

            WalletDtos.WalletBalanceResponse bal = walletService.getBalance(userId.toString());
            return BbpsDtos.CreditCardPayResponse.builder()
                    .success(false)
                    .transactionId(bbpsTxn.getId().toString())
                    .merchantRefNo(merchantRefNo)
                    .status("FAILED")
                    .amount(request.getAmount())
                    .convenienceFee(convenienceFee)
                    .totalAmount(totalPayable)
                    .cardLastFour(cardLastFour)
                    .cardIssuer(biller.getIssuer())
                    .customerName(customerName)
                    .customerMobile(request.getCustomerMobile())
                    .billerId(biller.getBillerId())
                    .billerName(biller.getBillerName())
                    .billNumber(request.getBillNumber())
                    .dueDate(request.getDueDate())
                    .statementDate(effectiveStatementDate)
                    .minimumDue(request.getMinimumDue())
                    .totalDue(request.getTotalDue())
                    .message(errReason + ". Amount has been refunded to your wallet.")
                    .walletBalance(bal.balance())
                    .createdAt(bbpsTxn.getCreatedAt())
                    .build();
        }
    }

    @Override
    public BbpsDtos.HistoryResponse getHistory(UUID userId, String category, String status, String search, Instant startDate, Instant endDate, Pageable pageable) {
        String cleanStatus = (status != null && !status.equalsIgnoreCase("ALL") && !status.isBlank()) ? status.toUpperCase() : null;
        String cleanCategory = (category != null && !category.equalsIgnoreCase("ALL") && !category.isBlank()) ? category.trim() : null;
        String cleanSearch = (search != null && !search.isBlank()) ? search.trim() : null;

        Page<BbpsTransaction> page = bbpsTransactionRepository.findWithFilters(userId, cleanStatus, cleanCategory, startDate, endDate, cleanSearch, pageable);

        List<BbpsDtos.HistoryItem> items = page.getContent().stream()
                .map(this::mapToHistoryItem)
                .toList();

        long totalTx = bbpsTransactionRepository.countByUserCategoryAndStatus(userId, cleanCategory, null);
        long successTx = bbpsTransactionRepository.countByUserCategoryAndStatus(userId, cleanCategory, "SUCCESS");
        long pendingTx = bbpsTransactionRepository.countByUserCategoryAndStatus(userId, cleanCategory, "PENDING")
                + bbpsTransactionRepository.countByUserCategoryAndStatus(userId, cleanCategory, "INITIATED");
        long failedTx = bbpsTransactionRepository.countByUserCategoryAndStatus(userId, cleanCategory, "FAILED");
        long refundedTx = bbpsTransactionRepository.countByUserCategoryAndStatus(userId, cleanCategory, "REFUNDED");

        BigDecimal totalVol = items.stream()
                .filter(i -> "SUCCESS".equalsIgnoreCase(i.getStatus()))
                .map(BbpsDtos.HistoryItem::getAmount)
                .reduce(BigDecimal.ZERO, BigDecimal::add);

        BbpsDtos.SummaryStats summary = BbpsDtos.SummaryStats.builder()
                .totalTransactions(totalTx)
                .successCount(successTx)
                .pendingCount(pendingTx)
                .failedCount(failedTx)
                .refundedCount(refundedTx)
                .totalVolume(totalVol)
                .build();

        return BbpsDtos.HistoryResponse.builder()
                .content(items)
                .page(page.getNumber())
                .size(page.getSize())
                .totalElements(page.getTotalElements())
                .totalPages(page.getTotalPages())
                .summary(summary)
                .build();
    }

    @Override
    @Transactional
    public void handlePushNotification(String encResponse) {
        log.info("Received push notification from BillAvenue");
        // Decrypted using shared workingKey in BillAvenueCryptoUtil
        // Process refund or status update idempotently
    }

    private BbpsTransaction findUserBbpsTxn(UUID userId, String txnId) {
        BbpsTransaction txn = bbpsTransactionRepository.findById(UUID.fromString(txnId))
                .orElseThrow(() -> new IllegalArgumentException("Transaction not found"));
        if (!txn.getUser().getId().equals(userId)) {
            throw new IllegalArgumentException("Unauthorized transaction access");
        }
        return txn;
    }

    private String resolveBillerName(String billerId) {
        if (billerId == null) return "Mobile Operator";
        String upper = billerId.trim().toUpperCase();
        if (upper.contains("AIRTEL")) return "Airtel";
        if (upper.contains("JIO")) return "Jio";
        if (upper.contains("VI") || upper.contains("VODA")) return "Vi";
        if (upper.contains("BSNL")) return "BSNL";
        if (upper.contains("MTNL")) return "MTNL";
        Optional<BbpsDtos.ElectricityBillerInfo> elec = electricityBillerRegistry.findById(billerId);
        if (elec.isPresent()) {
            return elec.get().getBillerName();
        }
        Optional<BbpsDtos.LoanBillerInfo> loan = loanBillerRegistry.findById(billerId);
        if (loan.isPresent()) {
            return loan.get().getBillerName();
        }
        Optional<BbpsDtos.CreditCardBillerInfo> cc = creditCardBillerRegistry.findById(billerId);
        if (cc.isPresent()) {
            return cc.get().getBillerName();
        }
        return "BBPS Provider";
    }

    private BbpsDtos.HistoryItem mapToHistoryItem(BbpsTransaction txn) {
        return BbpsDtos.HistoryItem.builder()
                .id(txn.getId().toString())
                .merchantRefNo(txn.getMerchantRefNo())
                .providerTxnId(txn.getProviderTxnId())
                .approvalRefNo(txn.getApprovalRefNo())
                .category(txn.getCategory())
                .billerId(txn.getBillerId())
                .billerName(txn.getBillerName())
                .circle(txn.getCircle())
                .mobileNumber(txn.getMobileNumber())
                .maskedMobileNumber(maskMobile(txn.getMobileNumber()))
                .consumerNumber(txn.getConsumerNumber())
                .customerName(txn.getCustomerName())
                .billNumber(txn.getBillNumber())
                .dueDate(txn.getDueDate())
                .convenienceFee(txn.getConvenienceFee())
                .planId(txn.getPlanId())
                .planDescription(txn.getPlanDescription())
                .amount(txn.getAmount())
                .status(txn.getStatus())
                .walletDebitRef(txn.getWalletDebitRef())
                .walletRefundRef(txn.getWalletRefundRef())
                .providerMessage(txn.getProviderMessage())
                .cardLastFour(txn.getCardLastFour())
                .cardIssuer(txn.getCardIssuer())
                .minimumDue(txn.getMinimumDue())
                .totalDue(txn.getTotalDue())
                .statementDate(txn.getStatementDate())
                .vehicleNumber(txn.getVehicleNumber())
                .fastagTagId(txn.getFastagTagId())
                .agentCode(txn.getAgentCode())
                .collectionRef(txn.getCollectionRef())
                .agentName(txn.getAgentName())
                .createdAt(txn.getCreatedAt())
                .completedAt(txn.getCompletedAt())
                .build();
    }

    private String maskMobile(String mobile) {
        if (mobile == null || mobile.length() < 10) return mobile;
        return mobile.substring(0, 2) + "******" + mobile.substring(mobile.length() - 2);
    }

    private List<BbpsDtos.PlanInfo> getCuratedPlans(String billerId) {
        List<BbpsDtos.PlanInfo> list = new ArrayList<>();
        if ("BILAVJIO000001".equals(billerId)) {
            // True 5G & Popular Daily Packs
            list.add(new BbpsDtos.PlanInfo("JIO_189", billerId, "Popular Plans", "Value", new BigDecimal("189.00"), "28 Days", "2.0 GB Total", "Unlimited Calls", "300 SMS", "Affordable Value Pack: 28 Days, 2GB Data + Unlimited Calls + 300 SMS."));
            list.add(new BbpsDtos.PlanInfo("JIO_198", billerId, "True 5G", "True 5G", new BigDecimal("198.00"), "14 Days", "2.0 GB/Day", "Unlimited 5G", "100 SMS/Day", "True 5G Unlimited Plan: 14 Days, 2GB/Day + Unlimited True 5G + Unlimited Calls."));
            list.add(new BbpsDtos.PlanInfo("JIO_239", billerId, "Popular Plans", "Popular", new BigDecimal("239.00"), "22 Days", "1.5 GB/Day", "Unlimited Calls", "100 SMS/Day", "1.5GB/Day Data for 22 Days Pack: Unlimited Calls + 100 SMS/Day."));
            list.add(new BbpsDtos.PlanInfo("JIO_249", billerId, "Popular Plans", "Popular", new BigDecimal("249.00"), "28 Days", "1.0 GB/Day", "Unlimited Calls", "100 SMS/Day", "Popular Plan: 28 Days, 1GB/Day Data + Unlimited Calls + 100 SMS/Day."));
            list.add(new BbpsDtos.PlanInfo("JIO_299", billerId, "Popular Plans", "Popular", new BigDecimal("299.00"), "28 Days", "1.5 GB/Day", "Unlimited Calls", "100 SMS/Day", "1.5GB/Day Data for 28 Days Pack: Unlimited Calls + 100 SMS/Day + Jio Apps."));
            list.add(new BbpsDtos.PlanInfo("JIO_319", billerId, "Popular Plans", "Calendar Month", new BigDecimal("319.00"), "Calendar Month", "1.5 GB/Day", "Unlimited Calls", "100 SMS/Day", "Calendar Month Pack: 1.5GB/Day Data + Unlimited Calls for full calendar month."));
            list.add(new BbpsDtos.PlanInfo("JIO_349", billerId, "True 5G", "True 5G", new BigDecimal("349.00"), "28 Days", "2.0 GB/Day", "Unlimited True 5G", "100 SMS/Day", "True 5G Unlimited Plan: 28 Days, 2GB/Day + Unlimited True 5G + Unlimited Voice."));
            list.add(new BbpsDtos.PlanInfo("JIO_399", billerId, "True 5G", "True 5G", new BigDecimal("399.00"), "28 Days", "2.5 GB/Day", "Unlimited True 5G", "100 SMS/Day", "True 5G Unlimited Plan: 28 Days, 2.5GB/Day + Unlimited True 5G + 100 SMS/Day."));
            list.add(new BbpsDtos.PlanInfo("JIO_449", billerId, "True 5G", "True 5G", new BigDecimal("449.00"), "28 Days", "3.0 GB/Day", "Unlimited True 5G", "100 SMS/Day", "True 5G Unlimited Plan: 28 Days, 3GB/Day + Unlimited True 5G + Unlimited Calls."));
            list.add(new BbpsDtos.PlanInfo("JIO_450", billerId, "True 5G", "True 5G", new BigDecimal("450.00"), "36 Days", "2.0 GB/Day", "Unlimited True 5G", "100 SMS/Day", "True 5G Unlimited Plan: 36 Days, 2GB/Day + Unlimited True 5G + Unlimited Voice."));
            list.add(new BbpsDtos.PlanInfo("JIO_459", billerId, "Popular Plans", "Gaming", new BigDecimal("459.00"), "28 Days", "2.0 GB/Day + 5GB", "Unlimited True 5G", "100 SMS/Day", "Affordable Gaming Pack: 28 Days, 2GB/Day + 5GB Extra Data + Unlimited Voice."));
            list.add(new BbpsDtos.PlanInfo("JIO_495", billerId, "Popular Plans", "Gaming", new BigDecimal("495.00"), "28 Days", "1.5 GB/Day + 5GB", "Unlimited Calls", "100 SMS/Day", "Youth & Gaming Pack: 28 Days, 1.5GB/Day + 5GB Extra + Unlimited Calls."));
            list.add(new BbpsDtos.PlanInfo("JIO_545", billerId, "Popular Plans", "Gaming", new BigDecimal("545.00"), "28 Days", "2.0 GB/Day + 5GB", "Unlimited True 5G", "100 SMS/Day", "Affordable Gaming Pack: 28 Days, 2GB/Day + 5GB Extra + True 5G."));
            list.add(new BbpsDtos.PlanInfo("JIO_579", billerId, "Popular Plans", "Popular", new BigDecimal("579.00"), "56 Days", "1.5 GB/Day", "Unlimited Calls", "100 SMS/Day", "1.5GB/Day Data for 56 Days Pack: Unlimited Calls + 100 SMS/Day."));
            list.add(new BbpsDtos.PlanInfo("JIO_629", billerId, "True 5G", "True 5G", new BigDecimal("629.00"), "56 Days", "2.0 GB/Day", "Unlimited True 5G", "100 SMS/Day", "True 5G Unlimited Plan: 56 Days, 2GB/Day + Unlimited True 5G + Unlimited Voice."));
            list.add(new BbpsDtos.PlanInfo("JIO_666", billerId, "Popular Plans", "Popular", new BigDecimal("666.00"), "70 Days", "1.5 GB/Day", "Unlimited Calls", "100 SMS/Day", "1.5GB/Day Data for 70 Days Pack: Unlimited Calls + 100 SMS/Day."));
            list.add(new BbpsDtos.PlanInfo("JIO_719", billerId, "True 5G", "True 5G", new BigDecimal("719.00"), "70 Days", "2.0 GB/Day", "Unlimited True 5G", "100 SMS/Day", "True 5G Unlimited Plan: 70 Days, 2GB/Day + Unlimited True 5G + Unlimited Calls."));
            list.add(new BbpsDtos.PlanInfo("JIO_749", billerId, "True 5G", "True 5G", new BigDecimal("749.00"), "72 Days", "2.0 GB/Day + 20GB", "Unlimited True 5G", "100 SMS/Day", "True 5G Unlimited Plan: 72 Days, 2GB/Day + 20GB Extra + Unlimited True 5G."));
            list.add(new BbpsDtos.PlanInfo("JIO_799", billerId, "Popular Plans", "Value", new BigDecimal("799.00"), "84 Days", "1.5 GB/Day", "Unlimited Calls", "100 SMS/Day", "Affordable Value Pack: 84 Days, 1.5GB/Day Data + Unlimited Calls."));
            list.add(new BbpsDtos.PlanInfo("JIO_859", billerId, "True 5G", "True 5G", new BigDecimal("859.00"), "84 Days", "2.0 GB/Day", "Unlimited True 5G", "100 SMS/Day", "True 5G Unlimited Plan: 84 Days, 2GB/Day + Unlimited True 5G + Unlimited Voice."));
            list.add(new BbpsDtos.PlanInfo("JIO_899", billerId, "True 5G", "True 5G", new BigDecimal("899.00"), "90 Days", "2.0 GB/Day + 20GB", "Unlimited True 5G", "100 SMS/Day", "True 5G Unlimited Plan: 90 Days, 2GB/Day + 20GB Extra + Unlimited True 5G."));
            list.add(new BbpsDtos.PlanInfo("JIO_999", billerId, "True 5G", "True 5G", new BigDecimal("999.00"), "98 Days", "2.0 GB/Day", "Unlimited True 5G", "100 SMS/Day", "True 5G Unlimited Plan: 98 Days, 2GB/Day + Unlimited True 5G + Unlimited Voice."));
            list.add(new BbpsDtos.PlanInfo("JIO_1028", billerId, "True 5G", "True 5G", new BigDecimal("1028.00"), "84 Days", "2.0 GB/Day", "Unlimited True 5G", "100 SMS/Day", "True 5G Unlimited Plan: 84 Days, 2GB/Day + Unlimited True 5G + Swiggy One Lite."));
            list.add(new BbpsDtos.PlanInfo("JIO_1199", billerId, "True 5G", "True 5G", new BigDecimal("1199.00"), "84 Days", "3.0 GB/Day", "Unlimited True 5G", "100 SMS/Day", "True 5G Unlimited Plan: 84 Days, 3GB/Day + Unlimited True 5G + 100 SMS/Day."));
            list.add(new BbpsDtos.PlanInfo("JIO_1899", billerId, "Annual Plans", "Value Annual", new BigDecimal("1899.00"), "336 Days", "24 GB Total", "Unlimited Calls", "3600 SMS", "Affordable Value Pack: 336 Days, 24GB Total Data + Unlimited Voice + 3600 SMS."));
            list.add(new BbpsDtos.PlanInfo("JIO_2025", billerId, "True 5G", "True 5G", new BigDecimal("2025.00"), "200 Days", "2.5 GB/Day", "Unlimited True 5G", "100 SMS/Day", "True 5G Unlimited Plan: 200 Days, 2.5GB/Day + Unlimited True 5G + Unlimited Voice."));
            list.add(new BbpsDtos.PlanInfo("JIO_3599", billerId, "Annual Plans", "Annual 5G", new BigDecimal("3599.00"), "365 Days", "2.5 GB/Day", "Unlimited True 5G", "100 SMS/Day", "1-Year Full Pack: 365 Days, 2.5GB/Day + Unlimited True 5G + Unlimited Voice."));
            list.add(new BbpsDtos.PlanInfo("JIO_3999", billerId, "Annual Plans", "Annual 5G", new BigDecimal("3999.00"), "365 Days", "2.5 GB/Day", "Unlimited True 5G", "100 SMS/Day", "Affordable Gaming Pack: 365 Days, 2.5GB/Day + FanCode + True 5G."));

            // Entertainment & OTT Included Plans
            list.add(new BbpsDtos.PlanInfo("JIO_329", billerId, "Entertainment", "JioSaavn Pro", new BigDecimal("329.00"), "28 Days", "1.5 GB/Day", "Unlimited Calls", "100 SMS/Day", "Entertainment Plan: 28 Days, 1.5GB/Day + JioSaavn Pro Included."));
            list.add(new BbpsDtos.PlanInfo("JIO_445", billerId, "Entertainment", "OTT Pack", new BigDecimal("445.00"), "28 Days", "2.0 GB/Day", "Unlimited True 5G", "100 SMS/Day", "Entertainment Plan: 28 Days, 2GB/Day + 10 OTT Apps Included + Unlimited 5G."));
            list.add(new BbpsDtos.PlanInfo("JIO_500", billerId, "Entertainment", "Mega Content", new BigDecimal("500.00"), "28 Days", "2.0 GB/Day", "Unlimited True 5G", "100 SMS/Day", "Mega Content Plan: 28 Days, 2GB/Day + Unlimited 5G + Entertainment Apps."));
            list.add(new BbpsDtos.PlanInfo("JIO_889", billerId, "Entertainment", "JioSaavn Pro", new BigDecimal("889.00"), "84 Days", "1.5 GB/Day", "Unlimited Calls", "100 SMS/Day", "Entertainment Plan: 84 Days, 1.5GB/Day + JioSaavn Pro Included."));
            list.add(new BbpsDtos.PlanInfo("JIO_949", billerId, "Entertainment", "JioHotstar", new BigDecimal("949.00"), "84 Days", "2.0 GB/Day", "Unlimited True 5G", "100 SMS/Day", "Entertainment Plan: 84 Days, 2GB/Day + JioHotstar Mobile Included + True 5G."));
            list.add(new BbpsDtos.PlanInfo("JIO_1000", billerId, "Entertainment", "Canva Pro", new BigDecimal("1000.00"), "365 Days", "NA", "NA", "NA", "Entertainment Plan: 365 Days, JioShield + Canva Pro + 5G @ ₹83/month."));
            list.add(new BbpsDtos.PlanInfo("JIO_1029", billerId, "Entertainment", "Prime Video", new BigDecimal("1029.00"), "84 Days", "2.0 GB/Day", "Unlimited True 5G", "100 SMS/Day", "Entertainment Plan: 84 Days, 2GB/Day + Amazon Prime Mobile Included + True 5G."));
            list.add(new BbpsDtos.PlanInfo("JIO_1049", billerId, "Entertainment", "SonyLIV + Zee5", new BigDecimal("1049.00"), "84 Days", "2.0 GB/Day", "Unlimited True 5G", "100 SMS/Day", "Entertainment Plan: 84 Days, 2GB/Day + SonyLIV + Zee5 Included + True 5G."));
            list.add(new BbpsDtos.PlanInfo("JIO_1299", billerId, "Entertainment", "Netflix", new BigDecimal("1299.00"), "84 Days", "2.0 GB/Day", "Unlimited True 5G", "100 SMS/Day", "Entertainment Plan: 84 Days, 2GB/Day + Netflix Included + True 5G."));
            list.add(new BbpsDtos.PlanInfo("JIO_1799", billerId, "Entertainment", "Netflix", new BigDecimal("1799.00"), "84 Days", "3.0 GB/Day", "Unlimited True 5G", "100 SMS/Day", "Entertainment Plan: 84 Days, 3GB/Day + Netflix Included + True 5G."));

            // Data Packs & True Unlimited 5G Upgrades
            list.add(new BbpsDtos.PlanInfo("JIO_11", billerId, "Data", "1 Hour", new BigDecimal("11.00"), "1 Hour", "10 GB", "NA", "NA", "10GB Data for 1 Hour high speed burst pack."));
            list.add(new BbpsDtos.PlanInfo("JIO_19", billerId, "Data", "1 Day", new BigDecimal("19.00"), "1 Day", "1.0 GB", "NA", "NA", "1GB Data for 1 Day Pack."));
            list.add(new BbpsDtos.PlanInfo("JIO_29", billerId, "Data", "2 Days", new BigDecimal("29.00"), "2 Days", "2.0 GB", "NA", "NA", "2GB Data for 2 Days Pack."));
            list.add(new BbpsDtos.PlanInfo("JIO_39", billerId, "Data", "3 Days", new BigDecimal("39.00"), "3 Days", "3.0 GB/Day", "NA", "NA", "3GB/Day Data for 3 Days Pack."));
            list.add(new BbpsDtos.PlanInfo("JIO_49", billerId, "Data", "1 Day", new BigDecimal("49.00"), "1 Day", "25 GB", "NA", "NA", "25GB Data for 1 Day Pack."));
            list.add(new BbpsDtos.PlanInfo("JIO_51", billerId, "True 5G", "Upgrade", new BigDecimal("51.00"), "Active Plan", "3.0 GB", "NA", "NA", "True Unlimited 5G Upgrade: 3GB Data + Unlimited 5G on base plan."));
            list.add(new BbpsDtos.PlanInfo("JIO_55", billerId, "Data", "3 Days", new BigDecimal("55.00"), "3 Days", "3.0 GB", "NA", "NA", "3GB Data for 3 Days Pack."));
            list.add(new BbpsDtos.PlanInfo("JIO_69", billerId, "Data", "7 Days", new BigDecimal("69.00"), "7 Days", "6.0 GB", "NA", "NA", "6GB Data for 7 Days Pack."));
            list.add(new BbpsDtos.PlanInfo("JIO_77", billerId, "Data", "5 Days", new BigDecimal("77.00"), "5 Days", "3.0 GB", "NA", "NA", "3GB Data for 5 Days Pack."));
            list.add(new BbpsDtos.PlanInfo("JIO_79", billerId, "Data", "30 Days", new BigDecimal("79.00"), "30 Days", "3.0 GB", "NA", "NA", "3GB Data for 30 Days Pack."));
            list.add(new BbpsDtos.PlanInfo("JIO_100", billerId, "Data", "30 Days", new BigDecimal("100.00"), "30 Days", "6.0 GB", "NA", "NA", "6GB Data for 30 Days Pack."));
            list.add(new BbpsDtos.PlanInfo("JIO_101", billerId, "True 5G", "Upgrade", new BigDecimal("101.00"), "Active Plan", "6.0 GB", "NA", "NA", "True Unlimited 5G Upgrade: 6GB Data + Unlimited 5G on base plan."));
            list.add(new BbpsDtos.PlanInfo("JIO_103", billerId, "Data", "28 Days", new BigDecimal("103.00"), "28 Days", "5.0 GB", "NA", "NA", "5GB Data for 28 Days Pack."));
            list.add(new BbpsDtos.PlanInfo("JIO_111", billerId, "Data", "28 Days", new BigDecimal("111.00"), "28 Days", "5.0 GB", "NA", "NA", "5GB Data for 28 Days Pack."));
            list.add(new BbpsDtos.PlanInfo("JIO_139", billerId, "Data", "7 Days", new BigDecimal("139.00"), "7 Days", "12 GB", "NA", "NA", "12GB Data for 7 Days Pack."));
            list.add(new BbpsDtos.PlanInfo("JIO_149", billerId, "Data", "30 Days", new BigDecimal("149.00"), "30 Days", "10 GB", "NA", "NA", "10GB Data for 30 Days Pack."));
            list.add(new BbpsDtos.PlanInfo("JIO_151", billerId, "True 5G", "Upgrade", new BigDecimal("151.00"), "Active Plan", "9.0 GB", "NA", "NA", "True Unlimited 5G Upgrade: 9GB Data + Unlimited 5G on base plan."));
            list.add(new BbpsDtos.PlanInfo("JIO_175", billerId, "Data", "28 Days", new BigDecimal("175.00"), "28 Days", "10 GB", "NA", "NA", "10GB Data for 28 Days Pack."));
            list.add(new BbpsDtos.PlanInfo("JIO_195", billerId, "Data", "30 Days", new BigDecimal("195.00"), "30 Days", "15 GB", "NA", "NA", "15GB Data for 30 Days Pack."));
            list.add(new BbpsDtos.PlanInfo("JIO_200", billerId, "Data", "28 Days", new BigDecimal("200.00"), "28 Days", "30 GB", "NA", "NA", "30GB Data for 28 Days Pack."));
            list.add(new BbpsDtos.PlanInfo("JIO_219", billerId, "Data", "30 Days", new BigDecimal("219.00"), "30 Days", "30 GB", "NA", "NA", "30GB Data for 30 Days Pack."));
            list.add(new BbpsDtos.PlanInfo("JIO_289", billerId, "Data", "30 Days", new BigDecimal("289.00"), "30 Days", "40 GB", "NA", "NA", "40GB Data for 30 Days Pack."));
            list.add(new BbpsDtos.PlanInfo("JIO_355", billerId, "Data", "30 Days", new BigDecimal("355.00"), "30 Days", "25 GB", "NA", "NA", "25GB Data for 30 Days Pack."));
            list.add(new BbpsDtos.PlanInfo("JIO_359", billerId, "Data", "30 Days", new BigDecimal("359.00"), "30 Days", "50 GB", "NA", "NA", "50GB Data for 30 Days Pack."));
            list.add(new BbpsDtos.PlanInfo("JIO_550", billerId, "Data", "84 Days", new BigDecimal("550.00"), "84 Days", "90 GB", "NA", "NA", "90GB Data for 84 Days Pack."));
            list.add(new BbpsDtos.PlanInfo("JIO_2000", billerId, "Data", "365 Days", new BigDecimal("2000.00"), "365 Days", "365 GB", "NA", "NA", "365GB Data for 365 Days Pack."));

            // Top-up Vouchers
            list.add(new BbpsDtos.PlanInfo("JIO_10", billerId, "Top-up", "Talktime", new BigDecimal("10.00"), "NA", "NA", "₹7.47 Talktime", "NA", "Rs 10 TopUp: ₹7.47 Main Balance Talktime."));
            list.add(new BbpsDtos.PlanInfo("JIO_20", billerId, "Top-up", "Talktime", new BigDecimal("20.00"), "NA", "NA", "₹14.95 Talktime", "NA", "Rs 20 TopUp: ₹14.95 Main Balance Talktime."));
            list.add(new BbpsDtos.PlanInfo("JIO_50", billerId, "Top-up", "Talktime", new BigDecimal("50.00"), "NA", "NA", "₹39.37 Talktime", "NA", "Rs 50 TopUp: ₹39.37 Main Balance Talktime."));

            // JioPhone & JioBharat Plans
            list.add(new BbpsDtos.PlanInfo("JIO_26", billerId, "JioPhone", "Add-on", new BigDecimal("26.00"), "28 Days", "2.0 GB", "NA", "NA", "JioPhone Addon: 2GB Data for 28 Days."));
            list.add(new BbpsDtos.PlanInfo("JIO_62", billerId, "JioPhone", "Add-on", new BigDecimal("62.00"), "28 Days", "6.0 GB", "NA", "NA", "JioPhone Addon: 6GB Data for 28 Days."));
            list.add(new BbpsDtos.PlanInfo("JIO_86", billerId, "JioPhone", "Daily", new BigDecimal("86.00"), "28 Days", "0.5 GB/Day", "Unlimited Calls", "NA", "JioPhone Pack: 0.5GB/Day + Unlimited Calls for 28 Days."));
            list.add(new BbpsDtos.PlanInfo("JIO_122", billerId, "JioPhone", "Daily", new BigDecimal("122.00"), "28 Days", "1.0 GB/Day", "Unlimited Calls", "NA", "JioPhone Pack: 1GB/Day + Unlimited Calls for 28 Days."));
            list.add(new BbpsDtos.PlanInfo("JIO_123", billerId, "JioPhone", "JioBharat", new BigDecimal("123.00"), "28 Days", "0.5 GB/Day", "Unlimited Calls", "300 SMS", "JioBharat Plan: 28 Days, 0.5GB/Day + Unlimited Voice + 300 SMS."));
            list.add(new BbpsDtos.PlanInfo("JIO_182", billerId, "JioPhone", "Daily", new BigDecimal("182.00"), "28 Days", "2.0 GB/Day", "Unlimited Calls", "NA", "JioPhone Pack: 2GB/Day + Unlimited Calls for 28 Days."));
            list.add(new BbpsDtos.PlanInfo("JIO_234", billerId, "JioPhone", "JioBharat", new BigDecimal("234.00"), "56 Days", "0.5 GB/Day", "Unlimited Calls", "300 SMS", "JioBharat Plan: 56 Days, 0.5GB/Day + Unlimited Voice + 300 SMS."));
            list.add(new BbpsDtos.PlanInfo("JIO_369", billerId, "JioPhone", "JioBharat", new BigDecimal("369.00"), "84 Days", "0.5 GB/Day", "Unlimited Calls", "300 SMS", "JioBharat Plan: 84 Days, 0.5GB/Day + Unlimited Voice + 300 SMS."));
            list.add(new BbpsDtos.PlanInfo("JIO_1234", billerId, "JioPhone", "JioBharat", new BigDecimal("1234.00"), "336 Days", "0.5 GB/Day", "Unlimited Calls", "300 SMS/28D", "JioBharat Plan: 336 Days, 0.5GB/Day + Unlimited Voice."));
        } else if ("BILAVAIRTEL001".equals(billerId)) {
            list.add(new BbpsDtos.PlanInfo("AIRTEL_199", billerId, "Popular Plans", "Value", new BigDecimal("199.00"), "28 Days", "2.0 GB Total", "Unlimited Calls", "100 SMS/Day", "Value Pack: Unlimited Calls + 2GB data total + 100 SMS/day for 28 days."));
            list.add(new BbpsDtos.PlanInfo("AIRTEL_299", billerId, "Popular Plans", "Unlimited", new BigDecimal("299.00"), "28 Days", "1.0 GB/Day", "Unlimited Calls", "100 SMS/Day", "Unlimited Calls + 1GB/day data + 100 SMS/day for 28 days."));
            list.add(new BbpsDtos.PlanInfo("AIRTEL_349", billerId, "Popular Plans", "Unlimited", new BigDecimal("349.00"), "28 Days", "1.5 GB/Day", "Unlimited Calls", "100 SMS/Day", "Standard 28 Days Pack: Unlimited Calls + 1.5GB/day data + 100 SMS/day."));
            list.add(new BbpsDtos.PlanInfo("AIRTEL_379", billerId, "Popular Plans", "Unlimited 5G", new BigDecimal("379.00"), "1 Month", "2.0 GB/Day", "Unlimited 5G", "100 SMS/Day", "Calendar Month: Unlimited Calls + 2GB/day + Unlimited 5G data."));
            list.add(new BbpsDtos.PlanInfo("AIRTEL_409", billerId, "Popular Plans", "Unlimited 5G", new BigDecimal("409.00"), "28 Days", "2.5 GB/Day", "Unlimited 5G", "100 SMS/Day", "Hero Pack: Unlimited Calls + 2.5GB/day + Unlimited 5G + Wynk Music."));
            list.add(new BbpsDtos.PlanInfo("AIRTEL_449", billerId, "Entertainment", "Disney+ Hotstar", new BigDecimal("449.00"), "28 Days", "3.0 GB/Day", "Unlimited 5G", "100 SMS/Day", "Hotstar Pack: 3GB/day + Unlimited 5G + Disney+ Hotstar 3 Months Mobile."));
            list.add(new BbpsDtos.PlanInfo("AIRTEL_579", billerId, "Truly Unlimited", "Unlimited", new BigDecimal("579.00"), "56 Days", "1.5 GB/Day", "Unlimited Calls", "100 SMS/Day", "56 Days Pack: Unlimited Calls + 1.5GB/day + 100 SMS/day for 56 days."));
            list.add(new BbpsDtos.PlanInfo("AIRTEL_649", billerId, "Truly Unlimited", "Unlimited 5G", new BigDecimal("649.00"), "56 Days", "2.0 GB/Day", "Unlimited 5G", "100 SMS/Day", "56 Days 5G Pack: Unlimited Calls + 2GB/day + Unlimited 5G data."));
            list.add(new BbpsDtos.PlanInfo("AIRTEL_859", billerId, "Truly Unlimited", "Unlimited", new BigDecimal("859.00"), "84 Days", "1.5 GB/Day", "Unlimited Calls", "100 SMS/Day", "84 Days Pack: Unlimited Calls + 1.5GB/day data + 100 SMS/day for 84 days."));
            list.add(new BbpsDtos.PlanInfo("AIRTEL_979", billerId, "Truly Unlimited", "Unlimited 5G", new BigDecimal("979.00"), "84 Days", "2.0 GB/Day", "Unlimited 5G", "100 SMS/Day", "84 Days Hero: Unlimited Calls + 2GB/day data + Unlimited 5G + RewardsMini."));
            list.add(new BbpsDtos.PlanInfo("AIRTEL_1199", billerId, "Entertainment", "Amazon Prime", new BigDecimal("1199.00"), "84 Days", "2.5 GB/Day", "Unlimited 5G", "100 SMS/Day", "Amazon Prime Pack: 84 Days, 2.5GB/day + Unlimited 5G + Amazon Prime Membership."));
            list.add(new BbpsDtos.PlanInfo("AIRTEL_1999", billerId, "Annual Plans", "Value Annual", new BigDecimal("1999.00"), "365 Days", "24 GB Total", "Unlimited Calls", "100 SMS/Day", "Annual Value: Unlimited Calls + 24GB total data + 100 SMS/day for 365 Days."));
            list.add(new BbpsDtos.PlanInfo("AIRTEL_3599", billerId, "Annual Plans", "Annual 5G", new BigDecimal("3599.00"), "365 Days", "2.0 GB/Day", "Unlimited 5G", "100 SMS/Day", "365 Days 1-Year Pack: Unlimited Calls + 2GB/day data + Unlimited 5G."));
            list.add(new BbpsDtos.PlanInfo("AIRTEL_22", billerId, "Data Add-On", "Data", new BigDecimal("22.00"), "1 Day", "1.0 GB", "NA", "NA", "1 GB data booster pack valid for 1 day."));
            list.add(new BbpsDtos.PlanInfo("AIRTEL_33", billerId, "Data Add-On", "Data", new BigDecimal("33.00"), "1 Day", "2.0 GB", "NA", "NA", "2 GB data booster pack valid for 1 day."));
            list.add(new BbpsDtos.PlanInfo("AIRTEL_77", billerId, "Data Add-On", "Data", new BigDecimal("77.00"), "Active Plan", "5.0 GB", "NA", "NA", "5 GB data booster valid till existing base plan validity."));
        } else if ("BILAVVI0000001".equals(billerId)) {
            list.add(new BbpsDtos.PlanInfo("VI_199", billerId, "Popular Plans", "Value", new BigDecimal("199.00"), "28 Days", "2.0 GB Total", "Unlimited Calls", "300 SMS", "Value Pack: Unlimited Voice, 2GB total data, 300 SMS for 28 days."));
            list.add(new BbpsDtos.PlanInfo("VI_299", billerId, "Popular Plans", "Unlimited", new BigDecimal("299.00"), "28 Days", "1.0 GB/Day", "Unlimited Calls", "100 SMS/Day", "Unlimited Voice, 1GB/day data, 100 SMS/day for 28 days."));
            list.add(new BbpsDtos.PlanInfo("VI_349", billerId, "Popular Plans", "Hero Unlimited", new BigDecimal("349.00"), "28 Days", "1.5 GB/Day", "Unlimited Calls", "100 SMS/Day", "Hero Unlimited: Binge All Night (12am-6am), Weekend Data Rollover, 1.5GB/day."));
            list.add(new BbpsDtos.PlanInfo("VI_365", billerId, "Popular Plans", "Hero Unlimited", new BigDecimal("365.00"), "28 Days", "2.0 GB/Day", "Unlimited Calls", "100 SMS/Day", "Hero Unlimited: 2GB/day data, Binge All Night, Weekend Rollover."));
            list.add(new BbpsDtos.PlanInfo("VI_409", billerId, "Popular Plans", "Hero Unlimited", new BigDecimal("409.00"), "28 Days", "2.5 GB/Day", "Unlimited Calls", "100 SMS/Day", "Hero Unlimited: 2.5GB/day data, Binge All Night, Weekend Rollover."));
            list.add(new BbpsDtos.PlanInfo("VI_449", billerId, "Popular Plans", "Hero Unlimited", new BigDecimal("449.00"), "28 Days", "3.0 GB/Day", "Unlimited Calls", "100 SMS/Day", "Hero Unlimited: 3GB/day data, Binge All Night, Weekend Rollover."));
            list.add(new BbpsDtos.PlanInfo("VI_579", billerId, "Truly Unlimited", "Hero Unlimited", new BigDecimal("579.00"), "56 Days", "1.5 GB/Day", "Unlimited Calls", "100 SMS/Day", "56 Days Hero Pack: Unlimited Calls + 1.5GB/day + Binge All Night."));
            list.add(new BbpsDtos.PlanInfo("VI_649", billerId, "Truly Unlimited", "Hero Unlimited", new BigDecimal("649.00"), "56 Days", "2.0 GB/Day", "Unlimited Calls", "100 SMS/Day", "56 Days Hero Pack: Unlimited Calls + 2GB/day + Binge All Night."));
            list.add(new BbpsDtos.PlanInfo("VI_859", billerId, "Truly Unlimited", "Hero Unlimited", new BigDecimal("859.00"), "84 Days", "1.5 GB/Day", "Unlimited Calls", "100 SMS/Day", "84 Days Pack: Unlimited Calls + 1.5GB/day + Binge All Night."));
            list.add(new BbpsDtos.PlanInfo("VI_979", billerId, "Truly Unlimited", "Hero Unlimited", new BigDecimal("979.00"), "84 Days", "2.0 GB/Day", "Unlimited Calls", "100 SMS/Day", "84 Days Hero Pack: Unlimited Calls + 2GB/day + Binge All Night."));
            list.add(new BbpsDtos.PlanInfo("VI_1999", billerId, "Annual Plans", "Value Annual", new BigDecimal("1999.00"), "365 Days", "24 GB Total", "Unlimited Calls", "3600 SMS", "Annual Value: Unlimited Calls + 24GB total data + 3600 SMS for 365 Days."));
            list.add(new BbpsDtos.PlanInfo("VI_3499", billerId, "Annual Plans", "Hero Annual", new BigDecimal("3499.00"), "365 Days", "1.5 GB/Day", "Unlimited Calls", "100 SMS/Day", "365 Days Hero Annual Pack: Unlimited Calls + 1.5GB/day data + Binge All Night."));
            list.add(new BbpsDtos.PlanInfo("VI_23", billerId, "Data Add-On", "Data", new BigDecimal("23.00"), "1 Day", "1.2 GB", "NA", "NA", "1.2 GB data booster pack valid for 1 day."));
            list.add(new BbpsDtos.PlanInfo("VI_39", billerId, "Data Add-On", "Data", new BigDecimal("39.00"), "3 Days", "3.0 GB", "NA", "NA", "3 GB data booster pack valid for 3 days."));
            list.add(new BbpsDtos.PlanInfo("VI_75", billerId, "Data Add-On", "Data", new BigDecimal("75.00"), "7 Days", "6.0 GB", "NA", "NA", "6 GB data booster pack valid for 7 days."));
        } else {
            // BSNL / MTNL
            list.add(new BbpsDtos.PlanInfo("BSNL_107", billerId, "Validity Extension", "Voice & Data", new BigDecimal("107.00"), "35 Days", "3.0 GB Total", "200 Mins Voice", "NA", "35 Days validity extension pack with 200 mins voice + 3GB data total."));
            list.add(new BbpsDtos.PlanInfo("BSNL_153", billerId, "Popular Plans", "Unlimited", new BigDecimal("153.00"), "26 Days", "1.0 GB/Day", "Unlimited Calls", "100 SMS/Day", "Unlimited Calls, 1GB/day data, 100 SMS/day for 26 days."));
            list.add(new BbpsDtos.PlanInfo("BSNL_197", billerId, "Popular Plans", "Unlimited", new BigDecimal("197.00"), "70 Days", "2.0 GB/Day (18 Days)", "Unlimited Calls (18 Days)", "100 SMS/Day", "70 Days SIM validity extension: Unlimited Voice + 2GB/day for first 18 days."));
            list.add(new BbpsDtos.PlanInfo("BSNL_199", billerId, "Popular Plans", "Unlimited", new BigDecimal("199.00"), "30 Days", "2.0 GB/Day", "Unlimited Calls", "100 SMS/Day", "Unlimited Voice, 2GB/day data, 100 SMS/day for 30 days."));
            list.add(new BbpsDtos.PlanInfo("BSNL_249", billerId, "Popular Plans", "Unlimited", new BigDecimal("249.00"), "45 Days", "2.0 GB/Day", "Unlimited Calls", "100 SMS/Day", "Unlimited Voice, 2GB/day data, 100 SMS/day for 45 days."));
            list.add(new BbpsDtos.PlanInfo("BSNL_397", billerId, "Truly Unlimited", "Voice & Data", new BigDecimal("397.00"), "150 Days", "2.0 GB/Day (30 Days)", "Unlimited Calls (30 Days)", "100 SMS/Day", "150 Days validity pack: Unlimited voice + 2GB/day for first 30 days."));
            list.add(new BbpsDtos.PlanInfo("BSNL_599", billerId, "Truly Unlimited", "Unlimited", new BigDecimal("599.00"), "84 Days", "3.0 GB/Day", "Unlimited Calls", "100 SMS/Day", "Unlimited Voice, 3GB/day data, 100 SMS/day for 84 days."));
            list.add(new BbpsDtos.PlanInfo("BSNL_1999", billerId, "Annual Plans", "Annual", new BigDecimal("1999.00"), "365 Days", "600 GB Total", "Unlimited Calls", "100 SMS/Day", "365 Days Annual pack: Unlimited Calls, 600GB lump-sum data, 100 SMS/day."));
            list.add(new BbpsDtos.PlanInfo("BSNL_2399", billerId, "Annual Plans", "Annual", new BigDecimal("2399.00"), "395 Days", "2.0 GB/Day", "Unlimited Calls", "100 SMS/Day", "395 Days Annual pack: Unlimited Calls, 2GB/day data, 100 SMS/day."));
        }
        return list;
    }

    private boolean isE133Error(BillAvenueDtos.BillFetchResponse resp) {
        if (resp == null) return false;
        if (resp.getResponseReason() != null && resp.getResponseReason().toUpperCase().contains("E133")) {
            return true;
        }
        if (resp.getErrorInfo() != null) {
            for (BillAvenueDtos.ErrorInfo err : resp.getErrorInfo()) {
                if (err != null && ("E133".equalsIgnoreCase(err.getErrorCode()) ||
                        (err.getErrorMessage() != null && err.getErrorMessage().toUpperCase().contains("E133")))) {
                    return true;
                }
            }
        }
        return false;
    }

    private boolean isE135Error(BillAvenueDtos.BillFetchResponse resp) {
        if (resp == null) return false;
        if (resp.getResponseReason() != null) {
            String r = resp.getResponseReason().toLowerCase();
            if (r.contains("e135") || r.contains("mandatory input parameter") || r.contains("mismatch")
                    || r.contains("ve007") || r.contains("ve008") || r.contains("ve009") || r.contains("ve010")
                    || r.contains("ve011") || r.contains("ve012") || r.contains("customer input parameter")) {
                return true;
            }
        }
        if (resp.getErrorInfo() != null) {
            for (BillAvenueDtos.ErrorInfo err : resp.getErrorInfo()) {
                if (err != null) {
                    String code = err.getErrorCode();
                    if ("E135".equalsIgnoreCase(code) || "VE007".equalsIgnoreCase(code) || "VE008".equalsIgnoreCase(code)
                            || "VE009".equalsIgnoreCase(code) || "VE010".equalsIgnoreCase(code) || "VE011".equalsIgnoreCase(code)
                            || "VE012".equalsIgnoreCase(code) || "BVR002".equalsIgnoreCase(code)) {
                        return true;
                    }
                    if (err.getErrorMessage() != null) {
                        String m = err.getErrorMessage().toLowerCase();
                        if (m.contains("e135") || m.contains("mandatory input parameter") || m.contains("mismatch")
                                || m.contains("input parameter") || m.contains("not present")) {
                            return true;
                        }
                    }
                }
            }
        }
        return false;
    }

    private List<BillAvenueDtos.InputParam> buildLoanInputParams(
            BbpsDtos.LoanBillerInfo biller,
            Map<String, String> customerParams,
            String customerMobile
    ) {
        List<BillAvenueDtos.InputParam> inputs = new ArrayList<>();
        String primaryLoanAccount = loanBillerRegistry.extractPrimaryLoanAccountNumber(customerParams);

        if (biller != null && biller.getInputParams() != null && !biller.getInputParams().isEmpty()) {
            for (BbpsDtos.InputParamInfo pInfo : biller.getInputParams()) {
                String pName = pInfo.getParamName();
                String val = null;

                if (customerParams != null) {
                    val = customerParams.get(pName);
                    if (val == null || val.isBlank()) {
                        for (Map.Entry<String, String> e : customerParams.entrySet()) {
                            if (e.getKey().equalsIgnoreCase(pName)) {
                                val = e.getValue();
                                break;
                            }
                        }
                    }
                }

                if ((val == null || val.isBlank()) && loanBillerRegistry.isLoanAccountIdentifier(pName)) {
                    val = primaryLoanAccount;
                }

                if ((val == null || val.isBlank()) && pName.toLowerCase().contains("mobile")) {
                    val = (customerMobile != null && !customerMobile.isBlank())
                            ? customerMobile
                            : (customerParams != null ? customerParams.get("Mobile Number") : null);
                }

                if (val != null && !val.isBlank() && !"UNKNOWN".equalsIgnoreCase(val)) {
                    inputs.add(BillAvenueDtos.InputParam.builder()
                            .paramName(pName.trim())
                            .paramValue(val.trim())
                            .build());
                }
            }
        }

        if (inputs.isEmpty() && customerParams != null) {
            for (Map.Entry<String, String> entry : customerParams.entrySet()) {
                if (entry.getValue() != null && !entry.getValue().isBlank()) {
                    inputs.add(BillAvenueDtos.InputParam.builder()
                            .paramName(entry.getKey().trim())
                            .paramValue(entry.getValue().trim())
                            .build());
                }
            }
        }

        return inputs;
    }

    private List<List<BillAvenueDtos.InputParam>> generateLoanParameterVariations(String loanAcct, String mobile) {
        List<List<BillAvenueDtos.InputParam>> variations = new ArrayList<>();
        if (loanAcct == null || loanAcct.isBlank() || "UNKNOWN".equalsIgnoreCase(loanAcct)) {
            return variations;
        }

        // Variation 1: Loan ID + Mobile Number
        if (mobile != null && !mobile.isBlank()) {
            variations.add(List.of(
                    BillAvenueDtos.InputParam.builder().paramName("Loan ID").paramValue(loanAcct).build(),
                    BillAvenueDtos.InputParam.builder().paramName("Mobile Number").paramValue(mobile).build()
            ));
        }

        // Variation 2: Loan ID only
        variations.add(List.of(
                BillAvenueDtos.InputParam.builder().paramName("Loan ID").paramValue(loanAcct).build()
        ));

        // Variation 3: Loan Account Number + Mobile Number
        if (mobile != null && !mobile.isBlank()) {
            variations.add(List.of(
                    BillAvenueDtos.InputParam.builder().paramName("Loan Account Number").paramValue(loanAcct).build(),
                    BillAvenueDtos.InputParam.builder().paramName("Mobile Number").paramValue(mobile).build()
            ));
        }

        // Variation 4: Loan Account Number only
        variations.add(List.of(
                BillAvenueDtos.InputParam.builder().paramName("Loan Account Number").paramValue(loanAcct).build()
        ));

        // Variation 5: LAN only
        variations.add(List.of(
                BillAvenueDtos.InputParam.builder().paramName("LAN").paramValue(loanAcct).build()
        ));

        // Variation 6: Loan Number
        variations.add(List.of(
                BillAvenueDtos.InputParam.builder().paramName("Loan Number").paramValue(loanAcct).build()
        ));

        return variations;
    }

    private List<List<BillAvenueDtos.InputParam>> generateCreditCardParameterVariations(
            String cardLast4,
            String rawCardDigits,
            String mobile
    ) {
        List<List<BillAvenueDtos.InputParam>> variations = new ArrayList<>();
        if ((cardLast4 == null || cardLast4.isBlank()) && (rawCardDigits == null || rawCardDigits.isBlank())) {
            return variations;
        }

        String c4 = (cardLast4 != null && !cardLast4.isBlank())
                ? cardLast4.trim()
                : (rawCardDigits.length() >= 4 ? rawCardDigits.substring(rawCardDigits.length() - 4) : rawCardDigits);
        String raw = (rawCardDigits != null && !rawCardDigits.isBlank()) ? rawCardDigits.trim() : c4;
        String mob = (mobile != null && !mobile.isBlank()) ? mobile.replaceAll("\\D", "").trim() : "";

        // Variation 1: "Last 4 Digits of Credit Card" + "Registered Mobile No" (Official BillAvenue Pages 31 & 46)
        if (!mob.isEmpty()) {
            variations.add(List.of(
                    BillAvenueDtos.InputParam.builder().paramName("Last 4 Digits of Credit Card").paramValue(c4).build(),
                    BillAvenueDtos.InputParam.builder().paramName("Registered Mobile No").paramValue(mob).build()
            ));
        }

        // Variation 2: Single parameter "Last 4 Digits of Credit Card" (When mobile is in customerInfo)
        variations.add(List.of(
                BillAvenueDtos.InputParam.builder().paramName("Last 4 Digits of Credit Card").paramValue(c4).build()
        ));

        // Variation 3: Reverse order "Registered Mobile No" + "Last 4 Digits of Credit Card"
        if (!mob.isEmpty()) {
            variations.add(List.of(
                    BillAvenueDtos.InputParam.builder().paramName("Registered Mobile No").paramValue(mob).build(),
                    BillAvenueDtos.InputParam.builder().paramName("Last 4 Digits of Credit Card").paramValue(c4).build()
            ));
        }

        // Variation 4: "Last 4 Digits of Credit Card" + "Mobile Number"
        if (!mob.isEmpty()) {
            variations.add(List.of(
                    BillAvenueDtos.InputParam.builder().paramName("Last 4 Digits of Credit Card").paramValue(c4).build(),
                    BillAvenueDtos.InputParam.builder().paramName("Mobile Number").paramValue(mob).build()
            ));
        }

        // Variation 5: "Last 4 Digits of Credit Card" + "Registered Mobile Number"
        if (!mob.isEmpty()) {
            variations.add(List.of(
                    BillAvenueDtos.InputParam.builder().paramName("Last 4 Digits of Credit Card").paramValue(c4).build(),
                    BillAvenueDtos.InputParam.builder().paramName("Registered Mobile Number").paramValue(mob).build()
            ));
        }

        // Variation 6: "Last 4 Digits of Credit Card" + "Registered Mobile No." (with dot)
        if (!mob.isEmpty()) {
            variations.add(List.of(
                    BillAvenueDtos.InputParam.builder().paramName("Last 4 Digits of Credit Card").paramValue(c4).build(),
                    BillAvenueDtos.InputParam.builder().paramName("Registered Mobile No.").paramValue(mob).build()
            ));
        }

        // Variation 7: "Last 4 digits of Credit Card" (lowercase d) + "Registered Mobile No"
        if (!mob.isEmpty()) {
            variations.add(List.of(
                    BillAvenueDtos.InputParam.builder().paramName("Last 4 digits of Credit Card").paramValue(c4).build(),
                    BillAvenueDtos.InputParam.builder().paramName("Registered Mobile No").paramValue(mob).build()
            ));
        }

        // Variation 8: "Credit Card Number" only
        variations.add(List.of(
                BillAvenueDtos.InputParam.builder().paramName("Credit Card Number").paramValue(raw).build()
        ));

        // Variation 9: "Credit Card Number" + "Registered Mobile No"
        if (!mob.isEmpty()) {
            variations.add(List.of(
                    BillAvenueDtos.InputParam.builder().paramName("Credit Card Number").paramValue(raw).build(),
                    BillAvenueDtos.InputParam.builder().paramName("Registered Mobile No").paramValue(mob).build()
            ));
        }

        // Variation 10: "Credit Card Number" + "Mobile Number"
        if (!mob.isEmpty()) {
            variations.add(List.of(
                    BillAvenueDtos.InputParam.builder().paramName("Credit Card Number").paramValue(raw).build(),
                    BillAvenueDtos.InputParam.builder().paramName("Mobile Number").paramValue(mob).build()
            ));
        }

        // Variation 11: "Credit Card Last 4 Digits"
        variations.add(List.of(
                BillAvenueDtos.InputParam.builder().paramName("Credit Card Last 4 Digits").paramValue(c4).build()
        ));

        // Variation 12: "Card Number"
        variations.add(List.of(
                BillAvenueDtos.InputParam.builder().paramName("Card Number").paramValue(raw).build()
        ));

        return variations;
    }

    // â”€â”€ FASTag Bill Payment Implementation â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€

    @Override
    public List<BbpsDtos.FastagBillerInfo> getFastagBillers(String search) {
        return fastagBillerRegistry.getAllBillers(search);
    }

    @Override
    public BbpsDtos.BillFetchResult fetchFastagBill(UUID userId, BbpsDtos.FastagFetchRequest request, String clientIp) {
        User user = userRepository.findById(userId)
                .orElseThrow(() -> new IllegalArgumentException("User not found"));

        boolean isServiceEnabled = userServiceRepository.findByUserIdAndServiceType(userId, ServiceType.BBPS)
                .map(UserService::getIsEnabled)
                .orElse(true);

        if (!isServiceEnabled) {
            log.warn("BBPS service disabled for user: {}", userId);
            throw new IllegalStateException("BBPS service is disabled for your account by administrator");
        }

        if (request.getCustomerMobile() == null || !request.getCustomerMobile().matches("^[6-9]\\d{9}$")) {
            throw new IllegalArgumentException("Valid 10-digit Indian mobile number starting with 6-9 is required");
        }

        BbpsDtos.FastagBillerInfo biller = fastagBillerRegistry.findById(request.getBillerId())
                .orElseThrow(() -> new IllegalArgumentException("Unknown or unmapped FASTag issuer: " + request.getBillerId()));

        // Sync with BillAvenue MDM Biller Info API if available (cached in-memory per 24h quota)
        try {
            BillAvenueDtos.BillerInfoResponse mdm = billAvenueClient.fetchBillerInfo(biller.getBillerId());
            if (mdm != null && mdm.isSuccess() && mdm.getInputParams() != null && !mdm.getInputParams().isEmpty()) {
                fastagBillerRegistry.updateFromMdm(biller.getBillerId(), mdm);
                biller = fastagBillerRegistry.findById(biller.getBillerId()).orElse(biller);
            }
        } catch (Exception mdmEx) {
            log.warn("MDM lookup error for FASTag biller {}: {}", biller.getBillerId(), mdmEx.getMessage());
        }

        fastagBillerRegistry.validateCustomerParams(biller, request.getCustomerParams());
        String vrn = fastagBillerRegistry.extractVehicleNumber(request.getCustomerParams());

        String sanitizedIp = (clientIp != null && clientIp.matches("^\\d{1,3}\\.\\d{1,3}\\.\\d{1,3}\\.\\d{1,3}$"))
                ? clientIp : "103.108.7.127";

        String initChannel = "AGT";
        String agentId = billAvenueClient.getAgentId();
        String customerMobile = request.getCustomerMobile().trim();
        String userEmail = (user.getEmail() != null && !user.getEmail().isBlank()) ? user.getEmail().trim() : "customer@rupiksha.in";

        List<BillAvenueDtos.InputParam> inputs = fastagBillerRegistry.buildFastagInputParams(
                biller, request.getCustomerParams(), request.getCustomerMobile());

        BillAvenueDtos.BillFetchResponse fetchResp = null;
        try {
            fetchResp = billAvenueClient.fetchBill(
                    biller.getBillerId(),
                    inputs,
                    customerMobile,
                    sanitizedIp,
                    initChannel,
                    userEmail
            );
        } catch (Exception ex) {
            log.warn("Initial FASTag bill fetch failed: {}. Attempting fallback parameter variations.", ex.getMessage());
        }

        // Parameter variation retry if initial fetch returned E135 / parameter mismatch or failed
        if (fetchResp == null || isE135Error(fetchResp) || (!fetchResp.isSuccess() && !fetchResp.isNoBillDue())) {
            List<List<BillAvenueDtos.InputParam>> variations = generateFastagParameterVariations(vrn, customerMobile);
            for (List<BillAvenueDtos.InputParam> varInputs : variations) {
                if (inputs != null && !inputs.isEmpty() && !varInputs.isEmpty() &&
                        inputs.get(0).getParamName().equalsIgnoreCase(varInputs.get(0).getParamName())) {
                    continue;
                }
                try {
                    log.info("Retrying FASTag bill fetch with parameter variation for {}: {}", biller.getBillerId(), varInputs);
                    BillAvenueDtos.BillFetchResponse retryResp = billAvenueClient.fetchBill(
                            biller.getBillerId(),
                            varInputs,
                            customerMobile,
                            sanitizedIp,
                            initChannel,
                            userEmail
                    );
                    if (retryResp != null && !isE135Error(retryResp)) {
                        fetchResp = retryResp;
                        inputs = varInputs;
                        fastagBillerRegistry.updateWorkingInputParams(biller.getBillerId(), varInputs);
                        log.info("FASTag bill fetch variation accepted by biller {} with param: {}",
                                biller.getBillerId(), varInputs.get(0).getParamName());
                        break;
                    }
                } catch (Exception retryEx) {
                    log.debug("FASTag variation attempt failed: {}", retryEx.getMessage());
                }
            }
        }

        // Cache fetch result if returned with a valid request ID
        if (fetchResp != null) {
            fetchResp.setInputParams(inputs);
            if (fetchResp.getFetchRequestId() != null && !fetchResp.getFetchRequestId().isBlank()) {
                fetchCache.put(fetchResp.getFetchRequestId().trim(), fetchResp);
            }
        }

        if (fetchResp != null && fetchResp.isSuccess()) {
            BigDecimal billAmount = BigDecimal.ZERO;
            if (fetchResp.getBillAmountPaise() > 0) {
                billAmount = BigDecimal.valueOf(fetchResp.getBillAmountPaise()).divide(BigDecimal.valueOf(100), 2, java.math.RoundingMode.HALF_UP);
            }

            List<BbpsDtos.InfoItemDto> addnlInfoList = new ArrayList<>();
            if (fetchResp.getAdditionalInfo() != null) {
                for (BillAvenueDtos.InfoItem item : fetchResp.getAdditionalInfo()) {
                    addnlInfoList.add(new BbpsDtos.InfoItemDto(item.getInfoName(), item.getInfoValue()));
                }
            }

            return BbpsDtos.BillFetchResult.builder()
                    .success(true)
                    .noBillDue(false)
                    .fetchRequestId(fetchResp.getFetchRequestId())
                    .billerId(biller.getBillerId())
                    .billerName(biller.getBillerName())
                    .consumerNumber(vrn)
                    .billAmount(billAmount)
                    .customerName(fetchResp.getCustomerName() != null && !fetchResp.getCustomerName().isBlank() ? fetchResp.getCustomerName() : "FASTag Customer")
                    .billNumber(fetchResp.getBillNumber())
                    .billDate(fetchResp.getBillDate())
                    .dueDate(fetchResp.getDueDate())
                    .billPeriod(fetchResp.getBillPeriod())
                    .customerParams(fastagBillerRegistry.sanitizeCustomerParams(request.getCustomerParams(), request.getCustomerMobile()))
                    .additionalInfo(addnlInfoList)
                    .message("FASTag details fetched successfully")
                    .build();
        }

        // Check if provider returned BFR004 (Payment received / zero bill due) or adhoc allowed
        String errCode = fetchResp != null ? fetchResp.getResponseCode() : "500";
        String errMsg = fetchResp != null ? fetchResp.getErrorMessage() : "FASTag bill fetch failed";

        if ("BFR004".equalsIgnoreCase(errCode) || (errMsg != null && errMsg.toLowerCase().contains("no bill"))) {
            String genReqId = com.rupiksha.backend.integration.bbps.util.BillAvenueCryptoUtil.generateRequestId();
            return BbpsDtos.BillFetchResult.builder()
                    .success(true)
                    .noBillDue(true)
                    .fetchRequestId(genReqId)
                    .billerId(biller.getBillerId())
                    .billerName(biller.getBillerName())
                    .consumerNumber(vrn)
                    .billAmount(BigDecimal.ZERO)
                    .customerName("FASTag User")
                    .customerParams(fastagBillerRegistry.sanitizeCustomerParams(request.getCustomerParams(), request.getCustomerMobile()))
                    .message("No outstanding dues on FASTag. You can recharge any desired amount.")
                    .build();
        }

        String friendlyMsg = mapFriendlyFastagError(errMsg, vrn, biller.getBillerName());

        return BbpsDtos.BillFetchResult.builder()
                .success(false)
                .billerId(biller.getBillerId())
                .billerName(biller.getBillerName())
                .consumerNumber(vrn)
                .errorCode(errCode)
                .message(friendlyMsg)
                .build();
    }

    @Override
    public BbpsDtos.FastagPayResponse payFastagBill(UUID userId, BbpsDtos.FastagPayRequest request, String clientIp) {
        User user = userRepository.findById(userId)
                .orElseThrow(() -> new IllegalArgumentException("User not found"));

        // 1. Verify service permission in user_services
        boolean isServiceEnabled = userServiceRepository.findByUserIdAndServiceType(userId, ServiceType.BBPS)
                .map(UserService::getIsEnabled)
                .orElse(true);

        if (!isServiceEnabled) {
            log.warn("BBPS service disabled for user: {}", userId);
            throw new IllegalStateException("BBPS service is disabled for your account by administrator");
        }

        // 2. Validate input
        if (request.getCustomerMobile() == null || !request.getCustomerMobile().matches("^[6-9]\\d{9}$")) {
            throw new IllegalArgumentException("Valid 10-digit Indian mobile number starting with 6-9 is required");
        }
        if (request.getAmount() == null || request.getAmount().compareTo(BigDecimal.ONE) < 0) {
            throw new IllegalArgumentException("FASTag recharge amount must be at least â‚¹1.00");
        }

        BbpsDtos.FastagBillerInfo biller = fastagBillerRegistry.findById(request.getBillerId())
                .orElseThrow(() -> new IllegalArgumentException("Unknown FASTag biller: " + request.getBillerId()));

        // Sync with BillAvenue MDM Biller Info API if available (cached in-memory per 24h quota)
        try {
            BillAvenueDtos.BillerInfoResponse mdm = billAvenueClient.fetchBillerInfo(biller.getBillerId());
            if (mdm != null && mdm.isSuccess() && mdm.getInputParams() != null && !mdm.getInputParams().isEmpty()) {
                fastagBillerRegistry.updateFromMdm(biller.getBillerId(), mdm);
                biller = fastagBillerRegistry.findById(biller.getBillerId()).orElse(biller);
            }
        } catch (Exception mdmEx) {
            log.warn("MDM lookup error for FASTag biller {}: {}", biller.getBillerId(), mdmEx.getMessage());
        }

        fastagBillerRegistry.validateCustomerParams(biller, request.getCustomerParams());
        String vrn = fastagBillerRegistry.extractVehicleNumber(request.getCustomerParams());

        BigDecimal convenienceFee = (request.getConvenienceFee() != null && request.getConvenienceFee().compareTo(BigDecimal.ZERO) > 0)
                ? request.getConvenienceFee()
                : BigDecimal.ZERO;
        BigDecimal totalPayable = request.getAmount().add(convenienceFee);

        // 3. Server-enforced Idempotency check
        String idempotencyKey = request.getIdempotencyKey();
        if (idempotencyKey == null || idempotencyKey.isBlank()) {
            idempotencyKey = "BBPS-FT-" + UUID.randomUUID();
        }

        Optional<BbpsTransaction> existingOpt = bbpsTransactionRepository.findByIdempotencyKey(idempotencyKey);
        if (existingOpt.isPresent()) {
            BbpsTransaction existing = existingOpt.get();
            log.info("Idempotent request duplicate detected for FASTag payment key: {}. Returning existing status: {}",
                    idempotencyKey, existing.getStatus());

            WalletDtos.WalletBalanceResponse currentBal = walletService.getBalance(userId.toString());
            return BbpsDtos.FastagPayResponse.builder()
                    .success("SUCCESS".equals(existing.getStatus()))
                    .transactionId(existing.getId().toString())
                    .merchantRefNo(existing.getMerchantRefNo())
                    .providerTxnId(existing.getProviderTxnId())
                    .approvalRefNo(existing.getApprovalRefNo())
                    .status(existing.getStatus())
                    .amount(existing.getAmount())
                    .convenienceFee(existing.getConvenienceFee())
                    .totalAmount(existing.getAmount().add(existing.getConvenienceFee() != null ? existing.getConvenienceFee() : BigDecimal.ZERO))
                    .vehicleNumber(existing.getVehicleNumber())
                    .customerName(existing.getCustomerName())
                    .customerMobile(existing.getMobileNumber())
                    .billerId(existing.getBillerId())
                    .billerName(existing.getBillerName())
                    .billNumber(existing.getBillNumber())
                    .dueDate(existing.getDueDate())
                    .message(existing.getProviderMessage() != null ? existing.getProviderMessage() : "Existing transaction returned")
                    .walletBalance(currentBal.balance())
                    .createdAt(existing.getCreatedAt())
                    .build();
        }

        // 4. Authoritative backend wallet balance enforcement
        BigDecimal availableBalance = getAvailableSpendableBalance(userId);
        if (availableBalance.compareTo(totalPayable) < 0) {
            log.warn("Insufficient wallet balance for user {}. Required: {}, Available: {}",
                    userId, totalPayable, availableBalance);
            throw new IllegalStateException("Insufficient wallet balance. Available: â‚¹" + availableBalance + ", Required: â‚¹" + totalPayable);
        }

        // 5. Generate unique references and build inputs
        String merchantRefNo = "BBPSFT" + System.currentTimeMillis() + UUID.randomUUID().toString().replaceAll("-", "").substring(0, 6).toUpperCase();

        String sanitizedIp = (clientIp != null && clientIp.matches("^\\d{1,3}\\.\\d{1,3}\\.\\d{1,3}\\.\\d{1,3}$"))
                ? clientIp : "103.108.7.127";

        List<BillAvenueDtos.InputParam> inputs = fastagBillerRegistry.buildFastagInputParams(
                biller, request.getCustomerParams(), request.getCustomerMobile());

        String effectiveRequestId = (request.getFetchRequestId() != null && !request.getFetchRequestId().isBlank())
                ? request.getFetchRequestId().trim()
                : null;

        String customerName = (request.getCustomerName() != null && !request.getCustomerName().isBlank() && !"NA".equalsIgnoreCase(request.getCustomerName().trim()))
                ? request.getCustomerName().trim()
                : "FASTag Customer";

        String effectiveBillDate = (request.getBillDate() != null && !request.getBillDate().isBlank() && !"N/A".equalsIgnoreCase(request.getBillDate().trim()))
                ? request.getBillDate().trim()
                : null;

        String effectiveDueDate = (request.getDueDate() != null && !request.getDueDate().isBlank() && !"N/A".equalsIgnoreCase(request.getDueDate().trim()))
                ? request.getDueDate().trim()
                : null;

        String effectiveBillNumber = (request.getBillNumber() != null && !request.getBillNumber().isBlank() && !"N/A".equalsIgnoreCase(request.getBillNumber().trim()))
                ? request.getBillNumber().trim()
                : null;

        String effectiveBillPeriod = (request.getBillPeriod() != null && !request.getBillPeriod().isBlank() && !"N/A".equalsIgnoreCase(request.getBillPeriod().trim()))
                ? request.getBillPeriod().trim()
                : "NA";

        List<BillAvenueDtos.InfoItem> addnlItems = new ArrayList<>();
        if (request.getAdditionalInfo() != null) {
            for (BbpsDtos.InfoItemDto dto : request.getAdditionalInfo()) {
                addnlItems.add(new BillAvenueDtos.InfoItem(dto.getInfoName(), dto.getInfoValue()));
            }
        }

        String rawBillerResponseXml = null;
        String rawAdditionalInfoXml = null;

        if (effectiveRequestId != null) {
            BillAvenueDtos.BillFetchResponse cached = fetchCache.get(effectiveRequestId);
            if (cached != null) {
                if (cached.getInputParams() != null && !cached.getInputParams().isEmpty()) {
                    inputs = cached.getInputParams();
                }
                if (cached.getRawBillerResponseXml() != null) {
                    String raw = cached.getRawBillerResponseXml();
                    if (!raw.contains("<billAmount>0</billAmount>") && !raw.contains("<billAmount>0.00</billAmount>")) {
                        rawBillerResponseXml = raw;
                    }
                }
                if (cached.getRawAdditionalInfoXml() != null) {
                    rawAdditionalInfoXml = cached.getRawAdditionalInfoXml();
                }
                if (cached.getAdditionalInfo() != null && !cached.getAdditionalInfo().isEmpty() && addnlItems.isEmpty()) {
                    addnlItems.addAll(cached.getAdditionalInfo());
                }
                if (customerName == null && cached.getCustomerName() != null && !cached.getCustomerName().isBlank()) {
                    customerName = cached.getCustomerName().trim();
                }
            }
        }

        // Sanitize customer params for JSON audit
        Map<String, String> safeCustomerParams = fastagBillerRegistry.sanitizeCustomerParams(
                request.getCustomerParams(), request.getCustomerMobile());

        String customerParamsJson = null;
        try {
            customerParamsJson = objectMapper.writeValueAsString(safeCustomerParams);
        } catch (Exception ignored) {}

        String additionalInfoJson = null;
        try {
            if (!addnlItems.isEmpty()) {
                additionalInfoJson = objectMapper.writeValueAsString(addnlItems);
            }
        } catch (Exception ignored) {}

        // 6. Persist Core Txn and BbpsTransaction in INITIATED state
        Txn txn = new Txn();
        txn.setUser(user);
        txn.setAmount(totalPayable);
        txn.setServiceType("BBPS_FASTAG");
        txn.setStatus(TransactionStatus.INITIATED);
        txn.setIdempotencyKey(idempotencyKey);
        txn = txnRepository.save(txn);

        BbpsTransaction bbpsTxn = new BbpsTransaction();
        bbpsTxn.setUser(user);
        bbpsTxn.setTxn(txn);
        bbpsTxn.setIdempotencyKey(idempotencyKey);
        bbpsTxn.setRequestId(effectiveRequestId != null ? effectiveRequestId : com.rupiksha.backend.integration.bbps.util.BillAvenueCryptoUtil.generateRequestId());
        bbpsTxn.setMerchantRefNo(merchantRefNo);
        bbpsTxn.setCategory("FASTag");
        bbpsTxn.setBillerId(biller.getBillerId());
        bbpsTxn.setBillerName(biller.getBillerName());
        bbpsTxn.setCircle("National");
        bbpsTxn.setMobileNumber(request.getCustomerMobile().trim());
        bbpsTxn.setConsumerNumber(vrn);
        bbpsTxn.setVehicleNumber(vrn);
        bbpsTxn.setCustomerName(customerName);
        bbpsTxn.setPaymentMode("Cash");
        bbpsTxn.setPaymentChannel("AGT");
        bbpsTxn.setBillNumber(effectiveBillNumber);
        bbpsTxn.setBillDate(effectiveBillDate);
        bbpsTxn.setDueDate(effectiveDueDate);
        bbpsTxn.setBillPeriod(effectiveBillPeriod);
        bbpsTxn.setConvenienceFee(convenienceFee);
        bbpsTxn.setCustomerParams(customerParamsJson);
        bbpsTxn.setAdditionalInfo(additionalInfoJson);
        bbpsTxn.setFetchRequestId(request.getFetchRequestId());
        bbpsTxn.setAmount(request.getAmount());
        bbpsTxn.setStatus("INITIATED");
        bbpsTxn = bbpsTransactionRepository.save(bbpsTxn);

        // 7. Atomically debit wallet using ledger-safe service debit
        String debitRef = txn.getId().toString();
        try {
            String debitDesc = "BBPS FASTag Recharge - " + biller.getBillerName() + " (" + vrn + ")";
            debitSpendableWallet(
                    userId,
                    totalPayable,
                    debitDesc,
                    WalletTransactionContext.BBPS_PAYMENT,
                    "BBPS",
                    clientIp != null ? clientIp : "127.0.0.1",
                    debitRef
            );
            bbpsTxn.setWalletDebitRef(debitRef);
            bbpsTxn = bbpsTransactionRepository.save(bbpsTxn);
        } catch (Exception e) {
            log.error("Failed to debit wallet for BBPS FASTag payment. MerchantRef: {}", merchantRefNo, e);
            txn.setStatus(TransactionStatus.FAILED);
            txnRepository.save(txn);

            bbpsTxn.setStatus("FAILED");
            bbpsTxn.setProviderMessage("Wallet debit failed: " + e.getMessage());
            bbpsTransactionRepository.save(bbpsTxn);

            throw new IllegalStateException("Wallet debit failed: " + e.getMessage());
        }

        // 8. Submit provider request to BillAvenue
        long paise = request.getAmount().multiply(BigDecimal.valueOf(100)).longValue();
        long convFeePaise = convenienceFee.multiply(BigDecimal.valueOf(100)).longValue();

        String remitterName = (user.getFullName() != null && !user.getFullName().isBlank()) ? user.getFullName().trim() : "Rupiksha Retailer";
        String userEmail = (user.getEmail() != null && !user.getEmail().isBlank()) ? user.getEmail().trim() : "customer@rupiksha.in";
        String cleanPaymentRefId = merchantRefNo.replaceAll("[^a-zA-Z0-9]", "");
        if (cleanPaymentRefId.length() > 35) {
            cleanPaymentRefId = cleanPaymentRefId.substring(0, 35);
        }

        // Per BillAvenue v2.8.7 (Pages 9-10 & 23), FASTag/toll billers often disable Cash (E0379)
        // and mandate electronic clearing modes (Internet Banking, Debit Card).
        // Channel INT supports Internet Banking and Debit Card with IP and MAC parameters.
        record FastagPaymentModeConfig(String mode, String channel, String accountInfo) {}
        List<FastagPaymentModeConfig> modeConfigs = List.of(
                new FastagPaymentModeConfig("Internet Banking", "INT", cleanPaymentRefId + "|" + cleanPaymentRefId),
                new FastagPaymentModeConfig("Debit Card", "INT", cleanPaymentRefId + "|" + cleanPaymentRefId),
                new FastagPaymentModeConfig("Cash", "AGT", "Cash Payment")
        );

        BillAvenueDtos.BillPayResponse payResp = null;
        String finalMode = "Internet Banking";
        String finalChannel = "INT";

        for (FastagPaymentModeConfig cfg : modeConfigs) {
            finalMode = cfg.mode();
            finalChannel = cfg.channel();

            BillAvenueDtos.BillPayXmlRequest xmlReq = BillAvenueDtos.BillPayXmlRequest.builder()
                    .fetchRequestId(effectiveRequestId)
                    .billerId(biller.getBillerId())
                    .customerMobile(request.getCustomerMobile().trim())
                    .customerEmail(userEmail)
                    .initChannel(cfg.channel())
                    .amountPaise(paise)
                    .billAmountPaise(paise)
                    .billDate(effectiveBillDate)
                    .billNumber(effectiveBillNumber)
                    .dueDate(effectiveDueDate)
                    .billPeriod(effectiveBillPeriod)
                    .customerName(customerName)
                    .additionalInfo(addnlItems.isEmpty() ? null : addnlItems)
                    .inputParams(inputs)
                    .clientTxnId(merchantRefNo)
                    .paymentMode(cfg.mode())
                    .remitterName(remitterName)
                    .remarks("FASTag Bill Payment")
                    .paymentAccountInfo(cfg.accountInfo())
                    .clientIp(sanitizedIp)
                    .billerAdhoc("true")
                    .quickPay("0")
                    .custConvFeePaise(convFeePaise)
                    .ccf1Paise(0L)
                    .rawBillerResponseXml(rawBillerResponseXml)
                    .rawAdditionalInfoXml(rawAdditionalInfoXml)
                    .build();

            try {
                payResp = billAvenueClient.payBillXml(xmlReq);
                if (payResp != null && payResp.isSuccess()) {
                    log.info("BillAvenue FASTag payment SUCCESS with mode: {}, channel: {}", cfg.mode(), cfg.channel());
                    break;
                }
                // If payment mode is disabled (E0379/E0380), fallback to next mode candidate
                if (payResp != null && isPaymentModeDisabledError(payResp)) {
                    log.warn("Payment mode {} disabled for FASTag biller {} ({}). Retrying with alternate mode.",
                            cfg.mode(), biller.getBillerId(), payResp.getErrorMessage());
                    continue;
                }
                // If failure is not a payment mode error, do not retry other payment modes
                break;
            } catch (BillAvenueTimeoutException te) {
                log.warn("BillAvenue timeout for FASTag payment ref: {}. Keeping transaction PENDING.", merchantRefNo, te);
                txn.setStatus(TransactionStatus.PENDING);
                txnRepository.save(txn);

                bbpsTxn.setPaymentMode(finalMode);
                bbpsTxn.setPaymentChannel(finalChannel);
                bbpsTxn.setStatus("PENDING");
                bbpsTxn.setProviderMessage("Transaction processing at FASTag issuing bank. Reconciling status.");
                bbpsTransactionRepository.save(bbpsTxn);

                WalletDtos.WalletBalanceResponse bal = walletService.getBalance(userId.toString());
                return BbpsDtos.FastagPayResponse.builder()
                        .success(false)
                        .transactionId(bbpsTxn.getId().toString())
                        .merchantRefNo(merchantRefNo)
                        .status("PENDING")
                        .amount(request.getAmount())
                        .convenienceFee(convenienceFee)
                        .totalAmount(totalPayable)
                        .vehicleNumber(vrn)
                        .customerName(customerName)
                        .customerMobile(request.getCustomerMobile())
                        .billerId(biller.getBillerId())
                        .billerName(biller.getBillerName())
                        .billNumber(request.getBillNumber())
                        .dueDate(request.getDueDate())
                        .message("FASTag recharge is processing with bank. Status will update shortly.")
                        .walletBalance(bal.balance())
                        .createdAt(bbpsTxn.getCreatedAt())
                        .build();
            } catch (Exception ex) {
                log.error("Exception calling BillAvenue for FASTag payment with mode {}. Ref: {}", cfg.mode(), merchantRefNo, ex);
                break;
            }
        }

        bbpsTxn.setPaymentMode(finalMode);
        bbpsTxn.setPaymentChannel(finalChannel);

        // 9. Process Provider Outcome
        if (payResp != null && payResp.isSuccess()) {
            log.info("BillAvenue FASTag payment SUCCESS. TxnRefId: {}, ApprovalRef: {}",
                    payResp.getTxnRefId(), payResp.getApprovalRefNumber());

            txn.setStatus(TransactionStatus.SUCCESS);
            txn.setProviderRef(payResp.getTxnRefId());
            txnRepository.save(txn);

            bbpsTxn.setStatus("SUCCESS");
            bbpsTxn.setProviderTxnId(payResp.getTxnRefId());
            bbpsTxn.setApprovalRefNo(payResp.getApprovalRefNumber());
            bbpsTxn.setValidationRefNo(payResp.getApprovalRefNumber());
            bbpsTxn.setProviderResponseCode(payResp.getResponseCode());
            bbpsTxn.setProviderMessage("FASTag recharge completed successfully");
            bbpsTxn.setCompletedAt(Instant.now());
            bbpsTxn = bbpsTransactionRepository.save(bbpsTxn);

            // Calculate and distribute commission if configured
            try {
                commissionService.processBbpsCommission(bbpsTxn);
            } catch (Exception commEx) {
                log.warn("Commission distribution failed for BBPS FASTag txn {}: {}", bbpsTxn.getId(), commEx.getMessage());
            }

            WalletDtos.WalletBalanceResponse bal = walletService.getBalance(userId.toString());
            return BbpsDtos.FastagPayResponse.builder()
                    .success(true)
                    .transactionId(bbpsTxn.getId().toString())
                    .merchantRefNo(merchantRefNo)
                    .providerTxnId(payResp.getTxnRefId())
                    .approvalRefNo(payResp.getApprovalRefNumber())
                    .status("SUCCESS")
                    .amount(request.getAmount())
                    .convenienceFee(convenienceFee)
                    .totalAmount(totalPayable)
                    .vehicleNumber(vrn)
                    .customerName(customerName)
                    .customerMobile(request.getCustomerMobile())
                    .billerId(biller.getBillerId())
                    .billerName(biller.getBillerName())
                    .billNumber(request.getBillNumber())
                    .dueDate(request.getDueDate())
                    .message("FASTag recharge completed successfully!")
                    .walletBalance(bal.balance())
                    .createdAt(bbpsTxn.getCreatedAt())
                    .build();
        } else {
            String errReason = payResp != null ? payResp.getErrorMessage() : "FASTag issuer bank rejected recharge";
            log.warn("BillAvenue FASTag payment failed. Code: {}, Reason: {}. Issuing refund.",
                    payResp != null ? payResp.getResponseCode() : "NULL", errReason);

            bbpsTxn.setComplianceCode(payResp != null ? payResp.getResponseCode() : "500");
            bbpsTxn.setComplianceReason(errReason);
            handleFailureAndRefund(userId, txn, bbpsTxn, totalPayable, errReason, clientIp);

            WalletDtos.WalletBalanceResponse bal = walletService.getBalance(userId.toString());
            return BbpsDtos.FastagPayResponse.builder()
                    .success(false)
                    .transactionId(bbpsTxn.getId().toString())
                    .merchantRefNo(merchantRefNo)
                    .status("FAILED")
                    .amount(request.getAmount())
                    .convenienceFee(convenienceFee)
                    .totalAmount(totalPayable)
                    .vehicleNumber(vrn)
                    .customerName(customerName)
                    .customerMobile(request.getCustomerMobile())
                    .billerId(biller.getBillerId())
                    .billerName(biller.getBillerName())
                    .billNumber(request.getBillNumber())
                    .dueDate(request.getDueDate())
                    .message(errReason + ". Amount has been refunded to your wallet.")
                    .walletBalance(bal.balance())
                    .createdAt(bbpsTxn.getCreatedAt())
                    .build();
        }
    }

    private String mapFriendlyFastagError(String rawMsg, String vrn, String billerName) {
        if (rawMsg == null || rawMsg.isBlank()) {
            return "Vehicle " + vrn + " details could not be retrieved from " + billerName + ". Please verify the vehicle plate number or select the correct FASTag issuing bank.";
        }
        String lower = rawMsg.toLowerCase();
        if (lower.contains("bvr001") || lower.contains("not found") || lower.contains("does not exist") ||
                lower.contains("invalid customer") || lower.contains("invalid account") || lower.contains("no record") ||
                lower.contains("tag not found") || lower.contains("vehicle not registered") || lower.contains("unregistered") ||
                lower.contains("e135") || lower.contains("mandatory input parameter")) {
            return "Vehicle plate " + vrn + " is not registered with " + billerName + ". Please verify the vehicle registration number or select your FASTag issuing bank.";
        }
        if (lower.contains("hotlist") || lower.contains("blacklist") || lower.contains("tag low balance") || lower.contains("inactive") || lower.contains("deactivated")) {
            return "FASTag for vehicle " + vrn + " is currently reported inactive/hotlisted by " + billerName + ". Please contact the bank.";
        }
        if (lower.contains("timeout") || lower.contains("timed out") || lower.contains("down") || lower.contains("unavailable")) {
            return billerName + " FASTag server is temporarily unresponsive. Please try again in a few moments.";
        }
        if (lower.contains("custom param") || lower.contains("cp1")) {
            return "Vehicle plate " + vrn + " format not recognized by " + billerName + ". Please ensure standard plate format (e.g. RJ14GU8645).";
        }
        return rawMsg;
    }

    private boolean isPaymentModeDisabledError(BillAvenueDtos.BillPayResponse resp) {
        if (resp == null) return false;
        String r = resp.getResponseReason() != null ? resp.getResponseReason().toLowerCase() : "";
        String m = resp.getErrorMessage() != null ? resp.getErrorMessage().toLowerCase() : "";
        String code = resp.getResponseCode() != null ? resp.getResponseCode() : "";
        return "E0379".equalsIgnoreCase(code) || "E0380".equalsIgnoreCase(code)
                || r.contains("e0379") || r.contains("e0380") || (r.contains("payment mode") && (r.contains("disable") || r.contains("not supported")))
                || m.contains("e0379") || m.contains("e0380") || (m.contains("payment mode") && (m.contains("disable") || m.contains("not supported")));
    }

    private List<List<BillAvenueDtos.InputParam>> generateFastagParameterVariations(String vrn, String mobile) {
        List<List<BillAvenueDtos.InputParam>> variations = new ArrayList<>();
        if (vrn == null || vrn.isBlank()) return variations;

        String cleanVrn = fastagBillerRegistry.cleanVehicleNumber(vrn);

        // FASTag in Bharat Connect / BillAvenue v2.8.7 strictly takes ONLY ONE vehicle registration parameter in <inputParams>.
        // "Vehicle Number" is the primary standard across most NPCI FASTag banks (SBI, ICICI, Axis, IDFC, BOB, Canara).
        variations.add(List.of(
                BillAvenueDtos.InputParam.builder().paramName("Vehicle Number").paramValue(cleanVrn).build()
        ));
        variations.add(List.of(
                BillAvenueDtos.InputParam.builder().paramName("Vehicle Registration Number").paramValue(cleanVrn).build()
        ));
        variations.add(List.of(
                BillAvenueDtos.InputParam.builder().paramName("VRN").paramValue(cleanVrn).build()
        ));
        variations.add(List.of(
                BillAvenueDtos.InputParam.builder().paramName("Vehicle Registered Number").paramValue(cleanVrn).build()
        ));
        variations.add(List.of(
                BillAvenueDtos.InputParam.builder().paramName("Vehicle Registration Number ID").paramValue(cleanVrn).build()
        ));
        variations.add(List.of(
                BillAvenueDtos.InputParam.builder().paramName("Vehicle Registration Number (VRN)").paramValue(cleanVrn).build()
        ));
        variations.add(List.of(
                BillAvenueDtos.InputParam.builder().paramName("Vehicle Registration Number/Wallet Number").paramValue(cleanVrn).build()
        ));
        variations.add(List.of(
                BillAvenueDtos.InputParam.builder().paramName("Vehicle Reg No").paramValue(cleanVrn).build()
        ));

        return variations;
    }

    // ── AGENT COLLECTION SERVICE METHODS ──────────────────────────────────────────

    @Override
    public List<BbpsDtos.AgentCollectionBillerInfo> getAgentCollectionBillers(String search) {
        return agentCollectionBillerRegistry.getAllBillers(search);
    }

    @Override
    public BbpsDtos.BillFetchResult fetchAgentCollectionBill(UUID userId, BbpsDtos.AgentCollectionFetchRequest request, String clientIp) {
        User user = userRepository.findById(userId)
                .orElseThrow(() -> new IllegalArgumentException("User not found"));

        boolean isServiceEnabled = userServiceRepository.findByUserIdAndServiceType(userId, ServiceType.BBPS)
                .map(UserService::getIsEnabled)
                .orElse(true);

        if (!isServiceEnabled) {
            log.warn("BBPS service disabled for user: {}", userId);
            throw new IllegalStateException("BBPS service is disabled for your account by administrator");
        }

        if (request.getCustomerMobile() == null || !request.getCustomerMobile().matches("^[6-9]\\d{9}$")) {
            throw new IllegalArgumentException("Valid 10-digit Indian mobile number starting with 6-9 is required");
        }

        BbpsDtos.AgentCollectionBillerInfo biller = agentCollectionBillerRegistry.findById(request.getBillerId())
                .orElseThrow(() -> new IllegalArgumentException("Unknown or unmapped Agent Collection institution: " + request.getBillerId()));

        // Sync with BillAvenue MDM Biller Info API if available (cached in-memory per 24h quota)
        try {
            com.fasterxml.jackson.databind.JsonNode jsonMdm = billAvenueClient.getBillerInfo(biller.getBillerId());
            if (jsonMdm != null) {
                boolean updated = agentCollectionBillerRegistry.updateFromJsonMdm(biller.getBillerId(), jsonMdm);
                if (updated) {
                    biller = agentCollectionBillerRegistry.findById(biller.getBillerId()).orElse(biller);
                }
            } else {
                BillAvenueDtos.BillerInfoResponse mdm = billAvenueClient.fetchBillerInfo(biller.getBillerId());
                if (mdm != null && mdm.isSuccess() && mdm.getInputParams() != null && !mdm.getInputParams().isEmpty()) {
                    agentCollectionBillerRegistry.updateFromMdm(biller.getBillerId(), mdm);
                    biller = agentCollectionBillerRegistry.findById(biller.getBillerId()).orElse(biller);
                }
            }
        } catch (Exception mdmEx) {
            log.warn("MDM lookup error for Agent Collection biller {}: {}", biller.getBillerId(), mdmEx.getMessage());
        }

        agentCollectionBillerRegistry.validateCustomerParams(biller, request.getCustomerParams());
        String agentCode = agentCollectionBillerRegistry.extractAgentCode(request.getCustomerParams());
        String collectionRef = agentCollectionBillerRegistry.extractCollectionRef(request.getCustomerParams());

        String sanitizedIp = (clientIp != null && clientIp.matches("^\\d{1,3}\\.\\d{1,3}\\.\\d{1,3}\\.\\d{1,3}$"))
                ? clientIp : "103.108.7.127";

        String customerMobile = request.getCustomerMobile().trim();
        String userEmail = (user.getEmail() != null && !user.getEmail().isBlank()) ? user.getEmail().trim() : "customer@rupiksha.in";

        List<BillAvenueDtos.InputParam> inputs = agentCollectionBillerRegistry.buildAgentCollectionInputParams(
                biller, request.getCustomerParams(), request.getCustomerMobile());
        if (inputs == null || inputs.isEmpty()) {
            inputs = agentCollectionBillerRegistry.getWorkingInputParams(biller.getBillerId());
        }

        // Multi-channel fallback: AGT (counter agent per BillAvenue config), MOB, and INT
        List<String> channelCandidates = List.of("AGT", "MOB", "INT");

        // Check if bill fetch is NOT_SUPPORTED by the biller
        boolean isFetchSupported = !"NOT_SUPPORTED".equalsIgnoreCase(biller.getBillerFetchRequirement());

        BillAvenueDtos.BillFetchResponse fetchResp = null;
        if (isFetchSupported) {
            for (String channel : channelCandidates) {
                try {
                    log.info("Attempting Agent Collection bill fetch for {} on channel {}: {}", biller.getBillerId(), channel, inputs);
                    fetchResp = billAvenueClient.fetchBill(
                            biller.getBillerId(),
                            inputs,
                            customerMobile,
                            sanitizedIp,
                            channel,
                            userEmail
                    );
                    if (fetchResp != null && (fetchResp.isSuccess() || fetchResp.isNoBillDue())) {
                        log.info("Agent Collection bill fetch SUCCESS on channel {} for biller {}", channel, biller.getBillerId());
                        break;
                    }
                } catch (Exception ex) {
                    log.warn("Agent Collection bill fetch attempt failed on channel {}: {}", channel, ex.getMessage());
                }

                // If channel returned E135 / parameter mismatch, retry parameter variations on this channel
                if (fetchResp == null || isE135Error(fetchResp) || (!fetchResp.isSuccess() && !fetchResp.isNoBillDue())) {
                    List<List<BillAvenueDtos.InputParam>> variations = agentCollectionBillerRegistry.generateParameterVariations(agentCode, collectionRef, customerMobile);
                    for (List<BillAvenueDtos.InputParam> varInputs : variations) {
                        try {
                            log.info("Retrying Agent Collection bill fetch with variation on channel {} for {}: {}",
                                    channel, biller.getBillerId(), varInputs);
                            BillAvenueDtos.BillFetchResponse retryResp = billAvenueClient.fetchBill(
                                    biller.getBillerId(),
                                    varInputs,
                                    customerMobile,
                                    sanitizedIp,
                                    channel,
                                    userEmail
                            );
                            if (retryResp != null && (retryResp.isSuccess() || retryResp.isNoBillDue())) {
                                fetchResp = retryResp;
                                inputs = varInputs;
                                agentCollectionBillerRegistry.updateWorkingInputParams(biller.getBillerId(), varInputs);
                                log.info("Agent Collection bill fetch variation accepted on channel {} for {} with params: {}",
                                        channel, biller.getBillerId(), varInputs);
                                break;
                            }
                        } catch (Exception retryEx) {
                            log.debug("Agent Collection variation attempt failed on channel {}: {}", channel, retryEx.getMessage());
                        }
                    }
                    if (fetchResp != null && (fetchResp.isSuccess() || fetchResp.isNoBillDue())) {
                        break;
                    }
                }
            }
        }

        // 2. If bill fetch returned E135 (or biller is adhoc / payment-only validation biller per Section 4.7):
        // Execute Biller Validation API call (billValidationRequest) only if validation is supported per MDM/Registry
        BillAvenueDtos.BillValidationResponse valResp = null;
        boolean isValidationSupported = !"NOT_SUPPORTED".equalsIgnoreCase(biller.getSupportBillValidation());
        if (isValidationSupported && (fetchResp == null || (!fetchResp.isSuccess() && !fetchResp.isNoBillDue()))) {
            log.info("Bill fetch not applicable or returned E135 for {}. Invoking Biller Validation API per Section 4.7.", biller.getBillerId());
            try {
                valResp = billAvenueClient.validateBillXml(biller.getBillerId(), inputs);
            } catch (Exception valEx) {
                log.warn("Initial Agent Collection validation call failed for {}: {}", biller.getBillerId(), valEx.getMessage());
            }

            // Retry validation across parameter variations if initial validation returned parameter mismatch
            if (valResp == null || !valResp.isSuccess()) {
                List<List<BillAvenueDtos.InputParam>> variations = agentCollectionBillerRegistry.generateParameterVariations(agentCode, collectionRef, customerMobile);
                for (List<BillAvenueDtos.InputParam> varInputs : variations) {
                    try {
                        log.info("Retrying Agent Collection validation with parameter variation for {}: {}", biller.getBillerId(), varInputs);
                        BillAvenueDtos.BillValidationResponse retryVal = billAvenueClient.validateBillXml(biller.getBillerId(), varInputs);
                        if (retryVal != null && retryVal.isSuccess()) {
                            valResp = retryVal;
                            inputs = varInputs;
                            agentCollectionBillerRegistry.updateWorkingInputParams(biller.getBillerId(), varInputs);
                            log.info("Agent Collection validation accepted by biller {} with params: {}", biller.getBillerId(), varInputs);
                            break;
                        } else if (retryVal != null && ("BVR001".equalsIgnoreCase(retryVal.getComplianceCode()) ||
                                "Incorrect / invalid customer account".equalsIgnoreCase(retryVal.getComplianceReason()))) {
                            // Definitive rejection from biller (account does not exist for this biller)
                            valResp = retryVal;
                            break;
                        }
                    } catch (Exception retryEx) {
                        log.debug("Agent Collection validation variation attempt failed: {}", retryEx.getMessage());
                    }
                }
            }
        }

        // Cache fetch result if returned with a valid request ID
        if (fetchResp != null) {
            fetchResp.setInputParams(inputs);
            if (fetchResp.getFetchRequestId() != null && !fetchResp.getFetchRequestId().isBlank()) {
                fetchCache.put(fetchResp.getFetchRequestId().trim(), fetchResp);
            }
        }

        // 3. Successful Biller Validation response
        if (valResp != null && valResp.isSuccess()) {
            List<BbpsDtos.InfoItemDto> addnlDtos = new ArrayList<>();
            if (valResp.getAdditionalInfo() != null) {
                for (BillAvenueDtos.InfoItem item : valResp.getAdditionalInfo()) {
                    addnlDtos.add(new BbpsDtos.InfoItemDto(item.getInfoName(), item.getInfoValue()));
                }
            }

            String custName = (valResp.getCustomerName() != null && !valResp.getCustomerName().isBlank() && !"NA".equalsIgnoreCase(valResp.getCustomerName().trim()))
                    ? valResp.getCustomerName().trim()
                    : null;

            String effectiveRef = (valResp.getApprovalRefNo() != null && !valResp.getApprovalRefNo().isBlank())
                    ? valResp.getApprovalRefNo().trim()
                    : com.rupiksha.backend.integration.bbps.util.BillAvenueCryptoUtil.generateRequestId();

            return BbpsDtos.BillFetchResult.builder()
                    .success(true)
                    .noBillDue(true)
                    .billerId(biller.getBillerId())
                    .billerName(biller.getBillerName())
                    .consumerNumber(agentCode)
                    .customerName(custName)
                    .billAmount(BigDecimal.ZERO)
                    .fetchRequestId(effectiveRef)
                    .customerParams(request.getCustomerParams())
                    .additionalInfo(addnlDtos)
                    .message("Account verified successfully. Flexible collection deposit accepted.")
                    .build();
        }

        // 4. Successful Bill Fetch response (or valid account with zero dues / payment already received)
        if (fetchResp != null && (fetchResp.isSuccess() || fetchResp.isNoBillDue())) {
            boolean isNoBillDue = fetchResp.isNoBillDue() || fetchResp.getBillAmountPaise() <= 0;
            BigDecimal billAmount = isNoBillDue
                    ? BigDecimal.ZERO
                    : BigDecimal.valueOf(fetchResp.getBillAmountPaise()).divide(BigDecimal.valueOf(100), 2, java.math.RoundingMode.HALF_UP);

            List<BbpsDtos.InfoItemDto> addnlDtos = new ArrayList<>();
            if (fetchResp.getAdditionalInfo() != null) {
                for (BillAvenueDtos.InfoItem item : fetchResp.getAdditionalInfo()) {
                    addnlDtos.add(new BbpsDtos.InfoItemDto(item.getInfoName(), item.getInfoValue()));
                }
            }

            String custName = (fetchResp.getCustomerName() != null && !fetchResp.getCustomerName().isBlank() && !"NA".equalsIgnoreCase(fetchResp.getCustomerName().trim()))
                    ? fetchResp.getCustomerName().trim()
                    : null;

            String message = isNoBillDue
                    ? "Account verified / Flexible collection deposit accepted"
                    : "Bill details fetched successfully";

            return BbpsDtos.BillFetchResult.builder()
                    .success(true)
                    .noBillDue(isNoBillDue)
                    .billerId(biller.getBillerId())
                    .billerName(biller.getBillerName())
                    .consumerNumber(agentCode)
                    .customerName(custName)
                    .billAmount(billAmount)
                    .billDate(fetchResp.getBillDate())
                    .dueDate(fetchResp.getDueDate())
                    .billNumber(fetchResp.getBillNumber())
                    .billPeriod(fetchResp.getBillPeriod())
                    .fetchRequestId(fetchResp.getFetchRequestId())
                    .customerParams(request.getCustomerParams())
                    .additionalInfo(addnlDtos)
                    .message(message)
                    .build();
        }

        // 2. If bill fetch is explicitly NOT_SUPPORTED by the biller (pure ad-hoc payment):
        if (!isFetchSupported) {
            String generatedRequestId = com.rupiksha.backend.integration.bbps.util.BillAvenueCryptoUtil.generateRequestId();
            return BbpsDtos.BillFetchResult.builder()
                    .success(true)
                    .noBillDue(true)
                    .billerId(biller.getBillerId())
                    .billerName(biller.getBillerName())
                    .consumerNumber(agentCode)
                    .customerName(null)
                    .billAmount(BigDecimal.ZERO)
                    .fetchRequestId(generatedRequestId)
                    .customerParams(request.getCustomerParams())
                    .message("Direct collection deposit accepted by biller.")
                    .build();
        }

        // 3. Bill fetch was attempted but rejected/failed by provider (e.g. invalid account / wrong biller)
        String errorMsg;
        String errorCode;
        if (valResp != null && !valResp.isSuccess() && valResp.getErrorMessage() != null && !valResp.getErrorMessage().isBlank()
                && !"VE015".equalsIgnoreCase(valResp.getComplianceCode())
                && !valResp.getErrorMessage().contains("VE015")
                && !valResp.getErrorMessage().toLowerCase().contains("validation api not supported")) {
            errorMsg = valResp.getErrorMessage().trim();
            errorCode = (valResp.getComplianceCode() != null && !valResp.getComplianceCode().isBlank())
                    ? valResp.getComplianceCode().trim()
                    : (valResp.getResponseCode() != null ? valResp.getResponseCode().trim() : "BVR001");
        } else if (fetchResp != null && fetchResp.getErrorMessage() != null && !fetchResp.getErrorMessage().isBlank()) {
            errorMsg = fetchResp.getErrorMessage().trim();
            errorCode = (fetchResp.getResponseCode() != null ? fetchResp.getResponseCode().trim() : "BVR001");
            if (errorMsg.contains("E135") && biller.getInputParams() != null && !biller.getInputParams().isEmpty()) {
                errorMsg = errorMsg + " [Schema: " + biller.getInputParams().stream().map(p -> p.getParamName() + (p.isOptional() ? " (opt)" : " (mandatory)")).toList() + "]";
            }
        } else {
            errorMsg = "Unable to verify agent account with " + biller.getBillerName() + ". Please verify the Agent ID / Code.";
            errorCode = "BVR001";
        }

        return BbpsDtos.BillFetchResult.builder()
                .success(false)
                .noBillDue(false)
                .billerId(biller.getBillerId())
                .billerName(biller.getBillerName())
                .consumerNumber(agentCode)
                .customerName(null)
                .billAmount(BigDecimal.ZERO)
                .customerParams(request.getCustomerParams())
                .errorCode(errorCode)
                .message(errorMsg)
                .build();
    }

    @Override
    public BbpsDtos.AgentCollectionPayResponse payAgentCollectionBill(UUID userId, BbpsDtos.AgentCollectionPayRequest request, String clientIp) {
        User user = userRepository.findById(userId)
                .orElseThrow(() -> new IllegalArgumentException("User not found"));

        // 1. Verify service permission in user_services
        boolean isServiceEnabled = userServiceRepository.findByUserIdAndServiceType(userId, ServiceType.BBPS)
                .map(UserService::getIsEnabled)
                .orElse(true);

        if (!isServiceEnabled) {
            log.warn("BBPS service disabled for user: {}", userId);
            throw new IllegalStateException("BBPS service is disabled for your account by administrator");
        }

        // 2. Validate input
        if (request.getCustomerMobile() == null || !request.getCustomerMobile().matches("^[6-9]\\d{9}$")) {
            throw new IllegalArgumentException("Valid 10-digit Indian mobile number starting with 6-9 is required");
        }
        if (request.getAmount() == null || request.getAmount().compareTo(BigDecimal.ONE) < 0) {
            throw new IllegalArgumentException("Collection amount must be at least ₹1.00");
        }

        BbpsDtos.AgentCollectionBillerInfo biller = agentCollectionBillerRegistry.findById(request.getBillerId())
                .orElseThrow(() -> new IllegalArgumentException("Unknown Agent Collection institution: " + request.getBillerId()));

        // Sync with BillAvenue MDM Biller Info API if available (cached in-memory per 24h quota)
        try {
            com.fasterxml.jackson.databind.JsonNode jsonMdm = billAvenueClient.getBillerInfo(biller.getBillerId());
            if (jsonMdm != null) {
                boolean updated = agentCollectionBillerRegistry.updateFromJsonMdm(biller.getBillerId(), jsonMdm);
                if (updated) {
                    biller = agentCollectionBillerRegistry.findById(biller.getBillerId()).orElse(biller);
                }
            } else {
                BillAvenueDtos.BillerInfoResponse mdm = billAvenueClient.fetchBillerInfo(biller.getBillerId());
                if (mdm != null && mdm.isSuccess() && mdm.getInputParams() != null && !mdm.getInputParams().isEmpty()) {
                    agentCollectionBillerRegistry.updateFromMdm(biller.getBillerId(), mdm);
                    biller = agentCollectionBillerRegistry.findById(biller.getBillerId()).orElse(biller);
                }
            }
        } catch (Exception mdmEx) {
            log.warn("MDM lookup error for Agent Collection biller {}: {}", biller.getBillerId(), mdmEx.getMessage());
        }

        agentCollectionBillerRegistry.validateCustomerParams(biller, request.getCustomerParams());
        String agentCode = request.getAgentCode() != null && !request.getAgentCode().isBlank()
                ? request.getAgentCode().trim()
                : agentCollectionBillerRegistry.extractAgentCode(request.getCustomerParams());
        String collectionRef = request.getCollectionRef() != null && !request.getCollectionRef().isBlank()
                ? request.getCollectionRef().trim()
                : agentCollectionBillerRegistry.extractCollectionRef(request.getCustomerParams());

        BigDecimal convenienceFee = (request.getConvenienceFee() != null && request.getConvenienceFee().compareTo(BigDecimal.ZERO) > 0)
                ? request.getConvenienceFee()
                : BigDecimal.ZERO;
        BigDecimal totalPayable = request.getAmount().add(convenienceFee);

        // 3. Server-enforced Idempotency check
        String idempotencyKey = request.getIdempotencyKey();
        if (idempotencyKey == null || idempotencyKey.isBlank()) {
            idempotencyKey = "BBPS-AC-" + UUID.randomUUID();
        }

        Optional<BbpsTransaction> existingOpt = bbpsTransactionRepository.findByIdempotencyKey(idempotencyKey);
        if (existingOpt.isPresent()) {
            BbpsTransaction existing = existingOpt.get();
            log.info("Idempotent request duplicate detected for Agent Collection payment key: {}. Returning existing status: {}",
                    idempotencyKey, existing.getStatus());

            WalletDtos.WalletBalanceResponse currentBal = walletService.getBalance(userId.toString());
            return BbpsDtos.AgentCollectionPayResponse.builder()
                    .success("SUCCESS".equals(existing.getStatus()))
                    .transactionId(existing.getId().toString())
                    .merchantRefNo(existing.getMerchantRefNo())
                    .providerTxnId(existing.getProviderTxnId())
                    .approvalRefNo(existing.getApprovalRefNo())
                    .status(existing.getStatus())
                    .amount(existing.getAmount())
                    .convenienceFee(existing.getConvenienceFee())
                    .totalAmount(existing.getAmount().add(existing.getConvenienceFee() != null ? existing.getConvenienceFee() : BigDecimal.ZERO))
                    .agentCode(existing.getAgentCode())
                    .collectionRef(existing.getCollectionRef())
                    .customerName(existing.getCustomerName())
                    .customerMobile(existing.getMobileNumber())
                    .billerId(existing.getBillerId())
                    .billerName(existing.getBillerName())
                    .billNumber(existing.getBillNumber())
                    .dueDate(existing.getDueDate())
                    .message(existing.getProviderMessage() != null ? existing.getProviderMessage() : "Existing transaction returned")
                    .walletBalance(currentBal.balance())
                    .createdAt(existing.getCreatedAt())
                    .build();
        }

        // 4. Authoritative backend wallet balance enforcement
        BigDecimal availableBalance = getAvailableSpendableBalance(userId);
        if (availableBalance.compareTo(totalPayable) < 0) {
            log.warn("Insufficient wallet balance for user {}. Required: {}, Available: {}",
                    userId, totalPayable, availableBalance);
            throw new IllegalStateException("Insufficient wallet balance. Available: ₹" + availableBalance + ", Required: ₹" + totalPayable);
        }

        // 5. Generate unique references and build inputs
        String merchantRefNo = "BBPSAC" + System.currentTimeMillis() + UUID.randomUUID().toString().replaceAll("-", "").substring(0, 6).toUpperCase();

        String sanitizedIp = (clientIp != null && clientIp.matches("^\\d{1,3}\\.\\d{1,3}\\.\\d{1,3}\\.\\d{1,3}$"))
                ? clientIp : "103.108.7.127";

        List<BillAvenueDtos.InputParam> inputs = agentCollectionBillerRegistry.buildAgentCollectionInputParams(
                biller, request.getCustomerParams(), request.getCustomerMobile());

        String effectiveRequestId = (request.getFetchRequestId() != null && !request.getFetchRequestId().isBlank())
                ? request.getFetchRequestId().trim()
                : null;

        String customerName = (request.getCustomerName() != null && !request.getCustomerName().isBlank() && !"NA".equalsIgnoreCase(request.getCustomerName().trim()))
                ? request.getCustomerName().trim()
                : ("Agent " + (agentCode != null ? agentCode : "Collection"));

        String effectiveBillDate = (request.getBillDate() != null && !request.getBillDate().isBlank() && !"N/A".equalsIgnoreCase(request.getBillDate().trim()))
                ? request.getBillDate().trim()
                : null;

        String effectiveDueDate = (request.getDueDate() != null && !request.getDueDate().isBlank() && !"N/A".equalsIgnoreCase(request.getDueDate().trim()))
                ? request.getDueDate().trim()
                : null;

        String effectiveBillNumber = (request.getBillNumber() != null && !request.getBillNumber().isBlank() && !"N/A".equalsIgnoreCase(request.getBillNumber().trim()))
                ? request.getBillNumber().trim()
                : null;

        String effectiveBillPeriod = (request.getBillPeriod() != null && !request.getBillPeriod().isBlank() && !"N/A".equalsIgnoreCase(request.getBillPeriod().trim()))
                ? request.getBillPeriod().trim()
                : "NA";

        List<BillAvenueDtos.InfoItem> addnlItems = new ArrayList<>();
        if (request.getAdditionalInfo() != null) {
            for (BbpsDtos.InfoItemDto dto : request.getAdditionalInfo()) {
                addnlItems.add(new BillAvenueDtos.InfoItem(dto.getInfoName(), dto.getInfoValue()));
            }
        }

        String rawBillerResponseXml = null;
        String rawAdditionalInfoXml = null;

        if (effectiveRequestId != null) {
            BillAvenueDtos.BillFetchResponse cached = fetchCache.get(effectiveRequestId);
            if (cached != null) {
                if (cached.getInputParams() != null && !cached.getInputParams().isEmpty()) {
                    inputs = cached.getInputParams();
                }
                if (cached.getRawBillerResponseXml() != null) {
                    String raw = cached.getRawBillerResponseXml();
                    if (!raw.contains("<billAmount>0</billAmount>") && !raw.contains("<billAmount>0.00</billAmount>")) {
                        rawBillerResponseXml = raw;
                    }
                }
                if (cached.getRawAdditionalInfoXml() != null) {
                    rawAdditionalInfoXml = cached.getRawAdditionalInfoXml();
                }
                if (cached.getAdditionalInfo() != null && !cached.getAdditionalInfo().isEmpty() && addnlItems.isEmpty()) {
                    addnlItems.addAll(cached.getAdditionalInfo());
                }
                if (customerName == null && cached.getCustomerName() != null && !cached.getCustomerName().isBlank()) {
                    customerName = cached.getCustomerName().trim();
                }
            }
        }

        // Sanitize customer params for JSON audit
        Map<String, String> safeCustomerParams = agentCollectionBillerRegistry.sanitizeCustomerParams(
                request.getCustomerParams(), request.getCustomerMobile());

        String customerParamsJson = null;
        try {
            customerParamsJson = objectMapper.writeValueAsString(safeCustomerParams);
        } catch (Exception ignored) {}

        String additionalInfoJson = null;
        try {
            if (!addnlItems.isEmpty()) {
                additionalInfoJson = objectMapper.writeValueAsString(addnlItems);
            }
        } catch (Exception ignored) {}

        // 6. Persist Core Txn and BbpsTransaction in INITIATED state
        Txn txn = new Txn();
        txn.setUser(user);
        txn.setAmount(totalPayable);
        txn.setServiceType("BBPS_AGENT_COLLECTION");
        txn.setStatus(TransactionStatus.INITIATED);
        txn.setIdempotencyKey(idempotencyKey);
        txn = txnRepository.save(txn);

        BbpsTransaction bbpsTxn = new BbpsTransaction();
        bbpsTxn.setUser(user);
        bbpsTxn.setTxn(txn);
        bbpsTxn.setIdempotencyKey(idempotencyKey);
        bbpsTxn.setRequestId(effectiveRequestId != null ? effectiveRequestId : com.rupiksha.backend.integration.bbps.util.BillAvenueCryptoUtil.generateRequestId());
        bbpsTxn.setMerchantRefNo(merchantRefNo);
        bbpsTxn.setCategory("Agent Collection");
        bbpsTxn.setBillerId(biller.getBillerId());
        bbpsTxn.setBillerName(biller.getBillerName());
        bbpsTxn.setCircle("National");
        bbpsTxn.setMobileNumber(request.getCustomerMobile().trim());
        bbpsTxn.setConsumerNumber(agentCode);
        bbpsTxn.setAgentCode(agentCode);
        bbpsTxn.setCollectionRef(collectionRef);
        bbpsTxn.setAgentName(customerName);
        bbpsTxn.setCustomerName(customerName);
        bbpsTxn.setPaymentMode("Cash");
        bbpsTxn.setPaymentChannel("AGT");
        bbpsTxn.setBillNumber(effectiveBillNumber);
        bbpsTxn.setBillDate(effectiveBillDate);
        bbpsTxn.setDueDate(effectiveDueDate);
        bbpsTxn.setBillPeriod(effectiveBillPeriod);
        bbpsTxn.setConvenienceFee(convenienceFee);
        bbpsTxn.setCustomerParams(customerParamsJson);
        bbpsTxn.setAdditionalInfo(additionalInfoJson);
        bbpsTxn.setFetchRequestId(request.getFetchRequestId());
        bbpsTxn.setAmount(request.getAmount());
        bbpsTxn.setStatus("INITIATED");
        bbpsTxn = bbpsTransactionRepository.save(bbpsTxn);

        // 7. Atomically debit wallet using ledger-safe service debit
        String debitRef = txn.getId().toString();
        try {
            String debitDesc = "BBPS Agent Collection - " + biller.getBillerName() + " (" + (agentCode != null ? agentCode : "") + ")";
            debitSpendableWallet(
                    userId,
                    totalPayable,
                    debitDesc,
                    WalletTransactionContext.BBPS_PAYMENT,
                    "BBPS",
                    clientIp != null ? clientIp : "127.0.0.1",
                    debitRef
            );
            bbpsTxn.setWalletDebitRef(debitRef);
            bbpsTxn = bbpsTransactionRepository.save(bbpsTxn);
        } catch (Exception e) {
            log.error("Failed to debit wallet for BBPS Agent Collection payment. MerchantRef: {}", merchantRefNo, e);
            txn.setStatus(TransactionStatus.FAILED);
            txnRepository.save(txn);

            bbpsTxn.setStatus("FAILED");
            bbpsTxn.setProviderMessage("Wallet debit failed: " + e.getMessage());
            bbpsTransactionRepository.save(bbpsTxn);

            throw new IllegalStateException("Wallet debit failed: " + e.getMessage());
        }

        // 8. Submit provider request to BillAvenue
        long paise = request.getAmount().multiply(BigDecimal.valueOf(100)).longValue();
        long convFeePaise = convenienceFee.multiply(BigDecimal.valueOf(100)).longValue();

        String remitterName = (user.getFullName() != null && !user.getFullName().isBlank()) ? user.getFullName().trim() : "Rupiksha Retailer";
        String userEmail = (user.getEmail() != null && !user.getEmail().isBlank()) ? user.getEmail().trim() : "customer@rupiksha.in";
        String cleanPaymentRefId = merchantRefNo.replaceAll("[^a-zA-Z0-9]", "");
        if (cleanPaymentRefId.length() > 35) {
            cleanPaymentRefId = cleanPaymentRefId.substring(0, 35);
        }

        record PaymentModeCandidate(String mode, String channel, String accountInfo) {}
        List<PaymentModeCandidate> modeCandidates = List.of(
                new PaymentModeCandidate("Cash", "AGT", "Cash Payment"),
                new PaymentModeCandidate("Internet Banking", "INT", cleanPaymentRefId + "|" + cleanPaymentRefId),
                new PaymentModeCandidate("Debit Card", "INT", cleanPaymentRefId + "|" + cleanPaymentRefId)
        );

        BillAvenueDtos.BillPayResponse payResp = null;
        String finalMode = "Cash";
        String finalChannel = "AGT";

        for (PaymentModeCandidate candidate : modeCandidates) {
            finalMode = candidate.mode();
            finalChannel = candidate.channel();

            BillAvenueDtos.BillPayXmlRequest xmlReq = BillAvenueDtos.BillPayXmlRequest.builder()
                    .fetchRequestId(effectiveRequestId)
                    .billerId(biller.getBillerId())
                    .customerMobile(request.getCustomerMobile().trim())
                    .customerEmail(userEmail)
                    .initChannel(candidate.channel())
                    .amountPaise(paise)
                    .billAmountPaise(paise)
                    .billDate(effectiveBillDate)
                    .billNumber(effectiveBillNumber)
                    .dueDate(effectiveDueDate)
                    .billPeriod(effectiveBillPeriod)
                    .customerName(customerName)
                    .additionalInfo(addnlItems.isEmpty() ? null : addnlItems)
                    .inputParams(inputs)
                    .clientTxnId(merchantRefNo)
                    .paymentMode(candidate.mode())
                    .remitterName(remitterName)
                    .remarks("Agent Collection Deposit")
                    .paymentAccountInfo(candidate.accountInfo())
                    .clientIp(sanitizedIp)
                    .billerAdhoc("true")
                    .quickPay("0")
                    .custConvFeePaise(convFeePaise)
                    .ccf1Paise(0L)
                    .rawBillerResponseXml(rawBillerResponseXml)
                    .rawAdditionalInfoXml(rawAdditionalInfoXml)
                    .build();

            try {
                payResp = billAvenueClient.payBillXml(xmlReq);
                if (payResp != null && payResp.isSuccess()) {
                    log.info("BillAvenue Agent Collection payment SUCCESS with mode: {}, channel: {}", candidate.mode(), candidate.channel());
                    break;
                }
                if (payResp != null && isPaymentModeDisabledError(payResp)) {
                    log.warn("Payment mode {} disabled for Agent Collection biller {} ({}). Retrying with alternate mode.",
                            candidate.mode(), biller.getBillerId(), payResp.getErrorMessage());
                    continue;
                }
                break;
            } catch (BillAvenueTimeoutException te) {
                log.warn("BillAvenue timeout for Agent Collection payment ref: {}. Keeping transaction PENDING.", merchantRefNo, te);
                txn.setStatus(TransactionStatus.PENDING);
                txnRepository.save(txn);

                bbpsTxn.setPaymentMode(finalMode);
                bbpsTxn.setPaymentChannel(finalChannel);
                bbpsTxn.setStatus("PENDING");
                bbpsTxn.setProviderMessage("Transaction processing with collection institution. Reconciling status.");
                bbpsTransactionRepository.save(bbpsTxn);

                WalletDtos.WalletBalanceResponse bal = walletService.getBalance(userId.toString());
                return BbpsDtos.AgentCollectionPayResponse.builder()
                        .success(false)
                        .transactionId(bbpsTxn.getId().toString())
                        .merchantRefNo(merchantRefNo)
                        .status("PENDING")
                        .amount(request.getAmount())
                        .convenienceFee(convenienceFee)
                        .totalAmount(totalPayable)
                        .agentCode(agentCode)
                        .collectionRef(collectionRef)
                        .customerName(customerName)
                        .customerMobile(request.getCustomerMobile())
                        .billerId(biller.getBillerId())
                        .billerName(biller.getBillerName())
                        .billNumber(request.getBillNumber())
                        .dueDate(request.getDueDate())
                        .message("Agent Collection deposit is processing with provider. Status will update shortly.")
                        .walletBalance(bal.balance())
                        .createdAt(bbpsTxn.getCreatedAt())
                        .build();
            } catch (Exception ex) {
                log.error("Exception calling BillAvenue for Agent Collection payment with mode {}. Ref: {}", candidate.mode(), merchantRefNo, ex);
                break;
            }
        }

        bbpsTxn.setPaymentMode(finalMode);
        bbpsTxn.setPaymentChannel(finalChannel);

        // 9. Process Provider Outcome
        if (payResp != null && payResp.isSuccess()) {
            log.info("BillAvenue Agent Collection payment SUCCESS. TxnRefId: {}, ApprovalRef: {}",
                    payResp.getTxnRefId(), payResp.getApprovalRefNumber());

            txn.setStatus(TransactionStatus.SUCCESS);
            txn.setProviderRef(payResp.getTxnRefId());
            txnRepository.save(txn);

            bbpsTxn.setStatus("SUCCESS");
            bbpsTxn.setProviderTxnId(payResp.getTxnRefId());
            bbpsTxn.setApprovalRefNo(payResp.getApprovalRefNumber());
            bbpsTxn.setValidationRefNo(payResp.getApprovalRefNumber());
            bbpsTxn.setProviderResponseCode(payResp.getResponseCode());
            bbpsTxn.setProviderMessage("Agent Collection payment completed successfully");
            bbpsTxn.setCompletedAt(Instant.now());
            bbpsTxn = bbpsTransactionRepository.save(bbpsTxn);

            // Calculate and distribute commission if configured
            try {
                commissionService.processBbpsCommission(bbpsTxn);
            } catch (Exception commEx) {
                log.error("Agent Collection commission processing error for txn {}: {}", merchantRefNo, commEx.getMessage());
            }

            WalletDtos.WalletBalanceResponse updatedBal = walletService.getBalance(userId.toString());
            return BbpsDtos.AgentCollectionPayResponse.builder()
                    .success(true)
                    .transactionId(bbpsTxn.getId().toString())
                    .merchantRefNo(merchantRefNo)
                    .providerTxnId(payResp.getTxnRefId())
                    .approvalRefNo(payResp.getApprovalRefNumber())
                    .status("SUCCESS")
                    .amount(request.getAmount())
                    .convenienceFee(convenienceFee)
                    .totalAmount(totalPayable)
                    .agentCode(agentCode)
                    .collectionRef(collectionRef)
                    .customerName(customerName)
                    .customerMobile(request.getCustomerMobile())
                    .billerId(biller.getBillerId())
                    .billerName(biller.getBillerName())
                    .billNumber(request.getBillNumber())
                    .dueDate(request.getDueDate())
                    .message("Agent Collection deposit successful")
                    .walletBalance(updatedBal.balance())
                    .createdAt(bbpsTxn.getCreatedAt())
                    .build();

        } else {
            String errReason = payResp != null ? payResp.getErrorMessage() : "Agent Collection institution rejected payment";
            log.warn("BillAvenue Agent Collection payment failed. Code: {}, Reason: {}. Issuing refund.",
                    payResp != null ? payResp.getResponseCode() : "NULL", errReason);

            bbpsTxn.setComplianceCode(payResp != null ? payResp.getResponseCode() : "500");
            bbpsTxn.setComplianceReason(errReason);
            handleFailureAndRefund(userId, txn, bbpsTxn, totalPayable, errReason, clientIp);

            WalletDtos.WalletBalanceResponse bal = walletService.getBalance(userId.toString());
            return BbpsDtos.AgentCollectionPayResponse.builder()
                    .success(false)
                    .transactionId(bbpsTxn.getId().toString())
                    .merchantRefNo(merchantRefNo)
                    .status("FAILED")
                    .amount(request.getAmount())
                    .convenienceFee(convenienceFee)
                    .totalAmount(totalPayable)
                    .agentCode(agentCode)
                    .collectionRef(collectionRef)
                    .customerName(customerName)
                    .customerMobile(request.getCustomerMobile())
                    .billerId(biller.getBillerId())
                    .billerName(biller.getBillerName())
                    .billNumber(request.getBillNumber())
                    .dueDate(request.getDueDate())
                    .message(errReason + ". Amount has been refunded to your wallet.")
                    .walletBalance(bal.balance())
                    .createdAt(bbpsTxn.getCreatedAt())
                    .build();
        }
    }

    @Override
    public Object getBillerInfo(String billerId) {
        String resolved = resolveBillAvenueBillerId(billerId);
        return billAvenueClient.getBillerInfo(resolved);
    }
}
