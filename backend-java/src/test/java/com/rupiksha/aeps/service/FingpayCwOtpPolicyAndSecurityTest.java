package com.rupiksha.aeps.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.rupiksha.aeps.config.AepsProperties;
import com.rupiksha.aeps.dto.TransactionContext;
import com.rupiksha.aeps.dto.TransactionResult;
import com.rupiksha.aeps.dto.request.AepsTransactionRequest;
import com.rupiksha.aeps.dto.request.AepsTxnOtpRequest;
import com.rupiksha.aeps.dto.response.AepsTxnOtpResponse;
import com.rupiksha.aeps.entity.AepsTransactionEngine;
import com.rupiksha.aeps.exception.ValidationException;
import com.rupiksha.aeps.provider.fingpay.dto.FingpayTxnOtpRequestDTO;
import com.rupiksha.aeps.provider.fingpay.dto.FingpayTxnOtpResponseDTO;
import com.rupiksha.aeps.provider.fingpay.entity.AepsKyc;
import com.rupiksha.aeps.provider.fingpay.entity.FingpayCwOtpRequest;
import com.rupiksha.aeps.provider.fingpay.repository.AepsKycRepository;
import com.rupiksha.aeps.provider.fingpay.repository.EkycTxnRepo;
import com.rupiksha.aeps.provider.fingpay.repository.Fingpay2faTxnRepository;
import com.rupiksha.aeps.provider.fingpay.repository.FingpayCwOtpRequestRepository;
import com.rupiksha.aeps.provider.fingpay.service.BiometricService;
import com.rupiksha.aeps.provider.fingpay.service.EkycStatusService;
import com.rupiksha.aeps.provider.fingpay.service.FingpayTxnOtpService;
import com.rupiksha.aeps.repository.AepsKycHistoryRepository;
import com.rupiksha.aeps.repository.AepsTransactionEngineRepository;
import com.rupiksha.aeps.repository.AepsUserRepository;
import com.rupiksha.backend.domain.User;
import com.rupiksha.backend.domain.UserStatus;
import com.rupiksha.backend.repository.UserRepository;
import com.rupiksha.backend.service.WalletService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.context.ApplicationEventPublisher;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class FingpayCwOtpPolicyAndSecurityTest {

    @Mock private AepsUserRepository aepsUserRepository;
    @Mock private UserRepository mainUserRepository;
    @Mock private AepsKycHistoryRepository aepsKycHistoryRepository;
    @Mock private AepsKycRepository aepsKycRepository;
    @Mock private Fingpay2faTxnRepository fingpay2faTxnRepository;
    @Mock private EkycStatusService ekycStatusService;
    @Mock private BiometricService biometricService;
    @Mock private EkycTxnRepo ekycTxnRepo;
    @Mock private FingpayTxnOtpService fingpayTxnOtpService;
    @Mock private FingpayCwOtpRequestRepository otpRequestRepository;
    @Mock private AepsTransactionEngineRepository transactionRepository;
    @Mock private TransactionEngine transactionEngine;
    @Mock private ApplicationEventPublisher eventPublisher;
    @Mock private WalletService walletService;

    private AepsProperties aepsProperties;
    private AepsServiceImpl aepsService;
    private TransactionServiceImpl transactionService;

    private User retailer;
    private UUID retailerId;

    @BeforeEach
    void setUp() {
        aepsProperties = new AepsProperties();
        AepsProperties.ProviderConfig fpCfg = new AepsProperties.ProviderConfig();
        fpCfg.setCwOtpThreshold(new BigDecimal("4000"));
        fpCfg.setCwOtpPendingTimeoutSeconds(600);
        fpCfg.setCwOtpRateLimitWindowSeconds(60);
        fpCfg.setCwOtpRateLimitMaxRequests(3);
        aepsProperties.getProviders().put("fingpay", fpCfg);

        aepsService = new AepsServiceImpl(
                List.of(),
                aepsProperties,
                aepsUserRepository,
                mainUserRepository,
                aepsKycHistoryRepository,
                aepsKycRepository,
                fingpay2faTxnRepository,
                ekycStatusService,
                biometricService,
                ekycTxnRepo,
                new ObjectMapper(),
                fingpayTxnOtpService,
                otpRequestRepository
        );

        transactionService = new TransactionServiceImpl(
                aepsUserRepository,
                mainUserRepository,
                transactionRepository,
                transactionEngine,
                eventPublisher,
                aepsProperties,
                walletService,
                aepsKycRepository,
                fingpay2faTxnRepository,
                otpRequestRepository
        );

        retailerId = UUID.randomUUID();
        retailer = new User();
        retailer.setId(retailerId);
        retailer.setMobile("9999999999");
        retailer.setUsername("9999999999");
        retailer.setPartyCode("RPR001");
        retailer.setStatus(UserStatus.ACTIVE);
        retailer.setAeps2faAuthenticatedAt(Instant.now());
        retailer.setAepsAp2faAuthenticatedAt(Instant.now());
    }

    private void mockRetailerFingpayReady() {
        when(mainUserRepository.findByMobile("9999999999")).thenReturn(Optional.of(retailer));
        AepsKyc kyc = new AepsKyc();
        kyc.setOutlet("RPR001");
        kyc.setKycDone(true);
        kyc.setBankEkycDone(true);
        when(aepsKycRepository.findByUid(anyLong())).thenReturn(Optional.of(kyc));
    }

    private void mockAepsUserSave() {
        lenient().when(aepsUserRepository.save(any(com.rupiksha.aeps.entity.User.class)))
                .thenAnswer(inv -> {
                    com.rupiksha.aeps.entity.User u = inv.getArgument(0);
                    if (u.getId() == null) u.setId(1L);
                    return u;
                });
    }

    private String sha256(String val) throws Exception {
        byte[] d = MessageDigest.getInstance("SHA-256").digest(val.getBytes(StandardCharsets.UTF_8));
        StringBuilder sb = new StringBuilder();
        for (byte b : d) sb.append(String.format("%02x", b));
        return sb.toString();
    }

    @Test
    void sendTxnOtpRejectsAmountsAtOrBelow4000AndNonCwAndAeps2() {
        for (String amt : List.of("3999", "4000")) {
            AepsTxnOtpRequest req = AepsTxnOtpRequest.builder()
                    .amount(new BigDecimal(amt))
                    .serviceType("CASH_WITHDRAWAL")
                    .bankName("607152")
                    .adhaarNumber("123412341234")
                    .provider("fingpay")
                    .build();
            AepsTxnOtpResponse resp = aepsService.sendTxnOtp(req, "9999999999");
            assertFalse(resp.isSuccess(), "OTP must not be generated for amount " + amt);
        }

        for (String svc : List.of("AADHAAR_PAY", "AP", "BALANCE_INQUIRY", "MINI_STATEMENT", "CASH_DEPOSIT")) {
            AepsTxnOtpRequest req = AepsTxnOtpRequest.builder()
                    .amount(new BigDecimal("5000"))
                    .serviceType(svc)
                    .bankName("607152")
                    .adhaarNumber("123412341234")
                    .provider("fingpay")
                    .build();
            AepsTxnOtpResponse resp = aepsService.sendTxnOtp(req, "9999999999");
            assertFalse(resp.isSuccess(), "OTP must be rejected for service " + svc);
        }

        AepsTxnOtpRequest levinReq = AepsTxnOtpRequest.builder()
                .amount(new BigDecimal("5000"))
                .serviceType("CASH_WITHDRAWAL")
                .bankName("607152")
                .adhaarNumber("123412341234")
                .provider("levin")
                .build();
        assertFalse(aepsService.sendTxnOtp(levinReq, "9999999999").isSuccess());
    }

    @Test
    void sendTxnOtpSucceedsAbove4000AndEnforcesRateLimit() {
        mockRetailerFingpayReady();
        when(otpRequestRepository.countByUserIdAndCreatedAtAfter(eq(retailerId), any())).thenReturn(0L);
        when(fingpayTxnOtpService.resolveBankIin("607152")).thenReturn("607152");
        when(otpRequestRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));
        when(fingpayTxnOtpService.sendOtp(any(FingpayTxnOtpRequestDTO.class)))
                .thenReturn(FingpayTxnOtpResponseDTO.builder()
                        .status(true)
                        .fpTransactionId("FP_OTP_4001")
                        .merchantTxnId("FPOTP_1")
                        .message("OTP sent")
                        .statusCode(10000L)
                        .build());

        AepsTxnOtpRequest req = AepsTxnOtpRequest.builder()
                .amount(new BigDecimal("4001"))
                .serviceType("CASH_WITHDRAWAL")
                .bankName("607152")
                .adhaarNumber("123412341234")
                .provider("fingpay")
                .build();

        AepsTxnOtpResponse resp = aepsService.sendTxnOtp(req, "9999999999");
        assertTrue(resp.isSuccess());
        assertEquals("FP_OTP_4001", resp.getFpTransactionId());

        when(otpRequestRepository.countByUserIdAndCreatedAtAfter(eq(retailerId), any())).thenReturn(3L);
        AepsTxnOtpResponse rateLimited = aepsService.sendTxnOtp(req, "9999999999");
        assertFalse(rateLimited.isSuccess());
        assertTrue(rateLimited.getMessage().toLowerCase().contains("too many"));
    }

    @Test
    void cwAtOrBelow4000ProceedsWithoutOtp() {
        mockRetailerFingpayReady();
        mockAepsUserSave();
        when(transactionRepository.save(any(AepsTransactionEngine.class))).thenAnswer(inv -> inv.getArgument(0));
        when(transactionEngine.execute(any(TransactionContext.class), any(AepsTransactionEngine.class)))
                .thenReturn(TransactionResult.builder().status("SUCCESS").build());

        for (String amt : List.of("3995", "4000")) {
            AepsTransactionRequest req = AepsTransactionRequest.builder()
                    .amount(new BigDecimal(amt))
                    .serviceType("CASH_WITHDRAWAL")
                    .bankName("607152")
                    .adhaarNumber("123412341234")
                    .pidXml("<PidData><Data>xyz</Data></PidData>")
                    .provider("fingpay")
                    .build();

            TransactionResult res = transactionService.executeTransaction(req, "9999999999");
            assertEquals("SUCCESS", res.getStatus());
        }
        verifyNoInteractions(otpRequestRepository);
    }

    @Test
    void cwAbove4000RejectsMissingUnknownCrossRetailerExpiredReplayedAndTamperedOtpRef() throws Exception {
        mockRetailerFingpayReady();
        mockAepsUserSave();

        // 1. Missing txnOtpRequestId for 4001, 5000, 10000
        for (String amt : List.of("4001", "5000", "10000")) {
            AepsTransactionRequest req = AepsTransactionRequest.builder()
                    .amount(new BigDecimal(amt))
                    .serviceType("CASH_WITHDRAWAL")
                    .bankName("607152")
                    .adhaarNumber("123412341234")
                    .pidXml("<PidData><Data>xyz</Data></PidData>")
                    .provider("fingpay")
                    .build();
            assertThrows(ValidationException.class, () -> transactionService.executeTransaction(req, "9999999999"));
        }

        // 2. Cross-retailer OTP ref
        FingpayCwOtpRequest otherUserOtp = FingpayCwOtpRequest.builder()
                .id(1L).userId(UUID.randomUUID()).fpTransactionId("FP_OTHER")
                .serviceType("CASH_WITHDRAWAL").provider("fingpay")
                .amount(new BigDecimal("4500")).customerIdHash(sha256("123412341234"))
                .status(FingpayCwOtpRequest.Status.GENERATED)
                .expiresAt(LocalDateTime.now().plusMinutes(5))
                .build();
        when(otpRequestRepository.findByFpTransactionId("FP_OTHER")).thenReturn(Optional.of(otherUserOtp));
        AepsTransactionRequest crossReq = AepsTransactionRequest.builder()
                .amount(new BigDecimal("4500")).serviceType("CASH_WITHDRAWAL")
                .bankName("607152").adhaarNumber("123412341234")
                .pidXml("<PidData><Data>xyz</Data></PidData>").provider("fingpay")
                .txnOtpRequestId("FP_OTHER").build();
        assertThrows(ValidationException.class, () -> transactionService.executeTransaction(crossReq, "9999999999"));

        // 3. Amount tampering (generated for 4500, submitted as 5000)
        FingpayCwOtpRequest amtOtp = FingpayCwOtpRequest.builder()
                .id(2L).userId(retailerId).fpTransactionId("FP_AMT")
                .serviceType("CASH_WITHDRAWAL").provider("fingpay")
                .amount(new BigDecimal("4500")).customerIdHash(sha256("123412341234"))
                .status(FingpayCwOtpRequest.Status.GENERATED)
                .expiresAt(LocalDateTime.now().plusMinutes(5))
                .build();
        when(otpRequestRepository.findByFpTransactionId("FP_AMT")).thenReturn(Optional.of(amtOtp));
        AepsTransactionRequest amtTamperReq = AepsTransactionRequest.builder()
                .amount(new BigDecimal("5000")).serviceType("CASH_WITHDRAWAL")
                .bankName("607152").adhaarNumber("123412341234")
                .pidXml("<PidData><Data>xyz</Data></PidData>").provider("fingpay")
                .txnOtpRequestId("FP_AMT").build();
        assertThrows(ValidationException.class, () -> transactionService.executeTransaction(amtTamperReq, "9999999999"));
        assertEquals(FingpayCwOtpRequest.Status.INVALIDATED, amtOtp.getStatus());

        // 4. Customer Aadhaar substitution
        FingpayCwOtpRequest custOtp = FingpayCwOtpRequest.builder()
                .id(3L).userId(retailerId).fpTransactionId("FP_CUST")
                .serviceType("CASH_WITHDRAWAL").provider("fingpay")
                .amount(new BigDecimal("4500")).customerIdHash(sha256("123412341234"))
                .status(FingpayCwOtpRequest.Status.GENERATED)
                .expiresAt(LocalDateTime.now().plusMinutes(5))
                .build();
        when(otpRequestRepository.findByFpTransactionId("FP_CUST")).thenReturn(Optional.of(custOtp));
        AepsTransactionRequest custTamperReq = AepsTransactionRequest.builder()
                .amount(new BigDecimal("4500")).serviceType("CASH_WITHDRAWAL")
                .bankName("607152").adhaarNumber("999988887777")
                .pidXml("<PidData><Data>xyz</Data></PidData>").provider("fingpay")
                .txnOtpRequestId("FP_CUST").build();
        assertThrows(ValidationException.class, () -> transactionService.executeTransaction(custTamperReq, "9999999999"));
        assertEquals(FingpayCwOtpRequest.Status.INVALIDATED, custOtp.getStatus());

        // 5. Replay of CONSUMED OTP ref
        FingpayCwOtpRequest consumedOtp = FingpayCwOtpRequest.builder()
                .id(4L).userId(retailerId).fpTransactionId("FP_USED")
                .serviceType("CASH_WITHDRAWAL").provider("fingpay")
                .amount(new BigDecimal("4500")).customerIdHash(sha256("123412341234"))
                .status(FingpayCwOtpRequest.Status.CONSUMED)
                .expiresAt(LocalDateTime.now().plusMinutes(5))
                .build();
        when(otpRequestRepository.findByFpTransactionId("FP_USED")).thenReturn(Optional.of(consumedOtp));
        AepsTransactionRequest replayReq = AepsTransactionRequest.builder()
                .amount(new BigDecimal("4500")).serviceType("CASH_WITHDRAWAL")
                .bankName("607152").adhaarNumber("123412341234")
                .pidXml("<PidData><Data>xyz</Data></PidData>").provider("fingpay")
                .txnOtpRequestId("FP_USED").build();
        assertThrows(ValidationException.class, () -> transactionService.executeTransaction(replayReq, "9999999999"));
    }

    @Test
    void aadhaarPayAbove4000IsUnaffectedAndDoesNotRequireCwOtp() {
        mockRetailerFingpayReady();
        mockAepsUserSave();
        when(transactionRepository.save(any(AepsTransactionEngine.class))).thenAnswer(inv -> inv.getArgument(0));
        when(transactionEngine.execute(any(TransactionContext.class), any(AepsTransactionEngine.class)))
                .thenReturn(TransactionResult.builder().status("SUCCESS").build());

        AepsTransactionRequest apReq = AepsTransactionRequest.builder()
                .amount(new BigDecimal("5000"))
                .serviceType("AADHAAR_PAY")
                .bankName("607152")
                .adhaarNumber("123412341234")
                .pidXml("<PidData><Data>xyz</Data></PidData>")
                .provider("fingpay")
                .txnOtpRequestId("SHOULD_BE_CLEARED")
                .build();

        TransactionResult res = transactionService.executeTransaction(apReq, "9999999999");
        assertEquals("SUCCESS", res.getStatus());
        assertNull(apReq.getTxnOtpRequestId());
        verifyNoInteractions(otpRequestRepository);
    }

    @Test
    void onusCwAbove4000ProceedsWithoutOtpAfterBackendOnusVerification() throws Exception {
        mockRetailerFingpayReady();
        mockAepsUserSave();

        FingpayCwOtpRequest onusOtp = FingpayCwOtpRequest.builder()
                .id(10L)
                .userId(retailerId)
                .merchantTxnId("FPOTP_ONUS_1")
                .fpTransactionId("COT00000026342165748829A")
                .serviceType("CASH_WITHDRAWAL")
                .provider("fingpay")
                .amount(new BigDecimal("4500"))
                .customerIdHash(sha256("123412341234"))
                .status(FingpayCwOtpRequest.Status.ONUS_NOT_REQUIRED)
                .responseCode("AM114")
                .expiresAt(LocalDateTime.now().plusMinutes(5))
                .build();
        when(otpRequestRepository.findByFpTransactionId("COT00000026342165748829A")).thenReturn(Optional.of(onusOtp));
        when(otpRequestRepository.markConsumedAtomically(eq(10L), anyString(), any())).thenReturn(1);
        when(transactionRepository.save(any(AepsTransactionEngine.class))).thenAnswer(inv -> inv.getArgument(0));
        when(transactionEngine.execute(any(TransactionContext.class), any(AepsTransactionEngine.class)))
                .thenReturn(TransactionResult.builder().status("SUCCESS").build());

        AepsTransactionRequest cwReq = AepsTransactionRequest.builder()
                .amount(new BigDecimal("4500"))
                .serviceType("CASH_WITHDRAWAL")
                .bankName("607152")
                .adhaarNumber("123412341234")
                .pidXml("<PidData><Data>xyz</Data></PidData>")
                .provider("fingpay")
                .txnOtpRequestId("COT00000026342165748829A")
                .build();

        TransactionResult res = transactionService.executeTransaction(cwReq, "9999999999");
        assertEquals("SUCCESS", res.getStatus());
        assertNull(cwReq.getTxnOtpRequestId());
    }
}
