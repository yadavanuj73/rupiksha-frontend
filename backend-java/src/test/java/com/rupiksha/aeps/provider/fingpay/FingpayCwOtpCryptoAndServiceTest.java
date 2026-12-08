package com.rupiksha.aeps.provider.fingpay;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.rupiksha.aeps.provider.fingpay.dto.CashWithdrawalRequest;
import com.rupiksha.aeps.provider.fingpay.dto.CashWithdrawalResponse;
import com.rupiksha.aeps.provider.fingpay.dto.FingpayTxnOtpRequestDTO;
import com.rupiksha.aeps.provider.fingpay.dto.FingpayTxnOtpResponseDTO;
import com.rupiksha.aeps.provider.fingpay.entity.AepsKyc;
import com.rupiksha.aeps.provider.fingpay.entity.FingBank;
import com.rupiksha.aeps.provider.fingpay.entity.FingpayTransaction;
import com.rupiksha.aeps.provider.fingpay.repository.AepsKycRepository;
import com.rupiksha.aeps.provider.fingpay.repository.FingBankRepository;
import com.rupiksha.aeps.provider.fingpay.repository.FingUserRepository;
import com.rupiksha.aeps.provider.fingpay.repository.FingpayTransactionRepository;
import com.rupiksha.aeps.provider.fingpay.service.CashWithdrawalService;
import com.rupiksha.aeps.provider.fingpay.service.FingpayTxnOtpService;
import com.rupiksha.aeps.provider.fingpay.util.FingpayEncryptionUtil;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.core.io.ClassPathResource;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.ResponseEntity;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestTemplate;

import javax.crypto.SecretKey;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.interfaces.RSAPublicKey;
import java.util.Base64;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class FingpayCwOtpCryptoAndServiceTest {

    private FingpayEncryptionUtil encryptionUtil;
    private ObjectMapper objectMapper;

    @Mock
    private FingBankRepository bankRepo;
    @Mock
    private AepsKycRepository aepsKycRepo;
    @Mock
    private FingUserRepository userRepo;
    @Mock
    private FingpayTransactionRepository txnRepo;
    @Mock
    private RestTemplate restTemplate;

    private FingpayTxnOtpService otpService;
    private CashWithdrawalService cwService;

    @BeforeEach
    void setUp() throws Exception {
        objectMapper = new ObjectMapper();
        encryptionUtil = new FingpayEncryptionUtil();
        ReflectionTestUtils.setField(encryptionUtil, "certFile", new ClassPathResource("fingpay.cer"));
        encryptionUtil.init();

        otpService = new FingpayTxnOtpService(encryptionUtil, bankRepo, aepsKycRepo, userRepo, objectMapper, restTemplate);
        ReflectionTestUtils.setField(otpService, "otpUrl", "https://fingpayap.tapits.in/fpaepsservice/api/auth/merchant/send/otp");
        ReflectionTestUtils.setField(otpService, "defaultDeviceImei", "10068311");
        ReflectionTestUtils.setField(otpService, "superMerchantId", 1407);
        ReflectionTestUtils.setField(otpService, "defaultBankIin", "607152");

        cwService = new CashWithdrawalService(encryptionUtil, txnRepo, bankRepo, aepsKycRepo, userRepo, objectMapper, restTemplate);
        ReflectionTestUtils.setField(cwService, "cwUrl", "https://fingpayap.tapits.in/fpaepsservice/api/cashWithdrawal/merchant/withdrawal");
        ReflectionTestUtils.setField(cwService, "deviceImei", "10068311");
        ReflectionTestUtils.setField(cwService, "superMerchantId", "1407");
    }

    @Test
    void publicKeyMatchesOfficialCertificateAndEncryptsWithBcProvider() throws Exception {
        assertNotNull(encryptionUtil.getPublicKey());
        assertEquals("RSA", encryptionUtil.getPublicKey().getAlgorithm());
        RSAPublicKey rsaKey = (RSAPublicKey) encryptionUtil.getPublicKey();
        assertEquals(4096, rsaKey.getModulus().bitLength());

        SecretKey sessionKey = encryptionUtil.generateSessionKey();
        assertEquals("AES", sessionKey.getAlgorithm());
        assertEquals(16, sessionKey.getEncoded().length); // 128-bit

        String eskey = encryptionUtil.encryptSessionKey(sessionKey);
        assertNotNull(eskey);
        byte[] eskeyBytes = Base64.getDecoder().decode(eskey);
        assertEquals(512, eskeyBytes.length); // 4096-bit RSA block

        String payload = "{\"transactionType\":\"CO\",\"serviceType\":\"CW\"}";
        String encBody = encryptionUtil.encryptBody(payload, sessionKey);
        assertNotNull(encBody);
        assertTrue(Base64.getDecoder().decode(encBody).length > 0);

        String hash = encryptionUtil.generateHash(payload);
        byte[] expectedDigest = MessageDigest.getInstance("SHA-256").digest(payload.getBytes(StandardCharsets.UTF_8));
        assertEquals(Base64.getEncoder().encodeToString(expectedDigest), hash);
    }

    @Test
    void sendOtpRejectsNonCashWithdrawalServiceType() {
        FingpayTxnOtpRequestDTO req = FingpayTxnOtpRequestDTO.builder()
                .uid(1L)
                .serviceType("AADHAAR_PAY")
                .transactionAmount(5000.0)
                .build();

        FingpayTxnOtpResponseDTO resp = otpService.sendOtp(req);
        assertFalse(resp.isStatus());
        assertTrue(resp.getMessage().contains("Cash Withdrawal"));
        verifyNoInteractions(restTemplate);
    }

    @Test
    void sendOtpPostsOfficialEndpointHeadersAndExtractsFpTransactionId() {
        FingBank bank = new FingBank();
        bank.setId(1L);
        bank.setIinno("607152");
        bank.setBankName("State Bank of India");
        when(bankRepo.findById(607152L)).thenReturn(Optional.empty());
        when(bankRepo.findAll()).thenReturn(List.of(bank));

        AepsKyc kyc = new AepsKyc();
        kyc.setUid(101L);
        kyc.setOutlet("RPR001");
        kyc.setMpin("4321");
        when(aepsKycRepo.findByUid(101L)).thenReturn(Optional.of(kyc));

        String mockRespJson = """
                {
                  "status": true,
                  "message": "Transaction fetched successfully",
                  "statusCode": 10000,
                  "data": {
                    "transactionTimestamp": "17/06/2026 14:25:10",
                    "transactionAmount": 4500.00,
                    "transactionStatus": "SUCCESS",
                    "responseCode": "00",
                    "bankResponseMessage": "Transaction Successful",
                    "bankRRN": "617214563278",
                    "transactionType": "CW",
                    "fpTransactionId": "FP20260617000123",
                    "merchantTxnId": "FPOTP123456"
                  }
                }
                """;
        when(restTemplate.exchange(
                eq("https://fingpayap.tapits.in/fpaepsservice/api/auth/merchant/send/otp"),
                eq(HttpMethod.POST),
                any(HttpEntity.class),
                eq(String.class)))
                .thenReturn(ResponseEntity.ok(mockRespJson));

        FingpayTxnOtpRequestDTO req = FingpayTxnOtpRequestDTO.builder()
                .uid(101L)
                .serviceType("CW")
                .transactionType("CO")
                .merchantTransactionId("FPOTP123456")
                .mobileNumber("9876543210")
                .latitude(17.3850)
                .longitude(78.4867)
                .transactionAmount(4500.0)
                .bankId("607152")
                .adhaarNumber("123412341234")
                .deviceId("352801082418919")
                .build();

        FingpayTxnOtpResponseDTO resp = otpService.sendOtp(req);

        assertTrue(resp.isStatus());
        assertEquals("FP20260617000123", resp.getFpTransactionId());
        assertEquals("FPOTP123456", resp.getMerchantTxnId());

        ArgumentCaptor<HttpEntity<String>> entityCaptor = ArgumentCaptor.forClass(HttpEntity.class);
        verify(restTemplate).exchange(
                eq("https://fingpayap.tapits.in/fpaepsservice/api/auth/merchant/send/otp"),
                eq(HttpMethod.POST),
                entityCaptor.capture(),
                eq(String.class));

        HttpHeaders headers = entityCaptor.getValue().getHeaders();
        assertNotNull(headers.getFirst("trnTimestamp"));
        assertNotNull(headers.getFirst("hash"));
        assertEquals("352801082418919", headers.getFirst("deviceIMEI"));
        assertNotNull(headers.getFirst("eskey"));
        assertNotNull(entityCaptor.getValue().getBody());
    }

    @Test
    void sendOtpMarksTimeoutAsUncertain() {
        FingBank bank = new FingBank();
        bank.setId(1L);
        bank.setIinno("607152");
        when(bankRepo.findById(607152L)).thenReturn(Optional.of(bank));

        AepsKyc kyc = new AepsKyc();
        kyc.setUid(101L);
        kyc.setOutlet("RPR001");
        kyc.setMpin("4321");
        when(aepsKycRepo.findByUid(101L)).thenReturn(Optional.of(kyc));

        when(restTemplate.exchange(anyString(), eq(HttpMethod.POST), any(HttpEntity.class), eq(String.class)))
                .thenThrow(new ResourceAccessException("Read timed out"));

        FingpayTxnOtpRequestDTO req = FingpayTxnOtpRequestDTO.builder()
                .uid(101L)
                .serviceType("CW")
                .mobileNumber("9876543210")
                .transactionAmount(4500.0)
                .bankId("607152")
                .adhaarNumber("123412341234")
                .build();

        FingpayTxnOtpResponseDTO resp = otpService.sendOtp(req);
        assertFalse(resp.isStatus());
        assertTrue(resp.isUncertain());
    }

    @Test
    void sendOtpReturnsOnusBypassWhenFingpayReturns10002OrAm114() {
        FingBank bank = new FingBank();
        bank.setId(3L);
        bank.setIinno("607152");
        when(bankRepo.findById(607152L)).thenReturn(Optional.of(bank));

        AepsKyc kyc = new AepsKyc();
        kyc.setUid(101L);
        kyc.setOutlet("RPR001");
        kyc.setMpin("4321");
        when(aepsKycRepo.findByUid(101L)).thenReturn(Optional.of(kyc));

        String onusRespJson = """
                {
                  "status": false,
                  "message": "OTP is not applicable for Onus transaction",
                  "statusCode": 10002,
                  "data": {
                    "fpTransactionId": "COT00000026342165748829A",
                    "merchantTxnId": "FPOTPC3C044564EF549",
                    "responseCode": "AM114"
                  }
                }
                """;
        when(restTemplate.exchange(anyString(), eq(HttpMethod.POST), any(HttpEntity.class), eq(String.class)))
                .thenReturn(ResponseEntity.ok(onusRespJson));

        FingpayTxnOtpRequestDTO req = FingpayTxnOtpRequestDTO.builder()
                .uid(101L)
                .serviceType("CW")
                .mobileNumber("9876543210")
                .transactionAmount(4500.0)
                .bankId("607152")
                .adhaarNumber("123412341234")
                .build();

        FingpayTxnOtpResponseDTO resp = otpService.sendOtp(req);
        assertTrue(resp.isStatus());
        assertFalse(resp.isOtpRequired());
        assertTrue(resp.isOnusBypass());
        assertEquals("AM114", resp.getResponseCode());
        assertEquals("COT00000026342165748829A", resp.getFpTransactionId());
    }

    @Test
    void cashWithdrawalServiceIncludesTxnOtpRequestIdInFinalPayload() {
        FingBank bank = new FingBank();
        bank.setId(1L);
        bank.setIinno("607152");
        when(bankRepo.findById(1L)).thenReturn(Optional.of(bank));

        AepsKyc kyc = new AepsKyc();
        kyc.setUid(101L);
        kyc.setOutlet("RPR001");
        kyc.setMpin("4321");
        when(aepsKycRepo.findByUid(101L)).thenReturn(Optional.of(kyc));
        when(txnRepo.save(any(FingpayTransaction.class))).thenAnswer(inv -> inv.getArgument(0));

        String cwRespJson = """
                {
                  "status": true,
                  "message": "Transaction Successful",
                  "data": {
                    "bankRRN": "617214563278",
                    "responseCode": "00",
                    "fingpayTransactionId": "FP_CW_999",
                    "transactionAmount": 4500.0
                  }
                }
                """;
        when(restTemplate.exchange(
                eq("https://fingpayap.tapits.in/fpaepsservice/api/cashWithdrawal/merchant/withdrawal"),
                eq(HttpMethod.POST),
                any(HttpEntity.class),
                eq(String.class)))
                .thenReturn(ResponseEntity.ok(cwRespJson));

        CashWithdrawalRequest cwReq = new CashWithdrawalRequest();
        cwReq.setUid(101L);
        cwReq.setBankId(1L);
        cwReq.setMobile("9876543210");
        cwReq.setAadhar("123412341234");
        cwReq.setAmount(4500.0);
        cwReq.setTxnOtpRequestId("FP20260617000123");

        CashWithdrawalResponse resp = cwService.process(cwReq);
        assertEquals("SUCCESS", resp.getStatus());

        ArgumentCaptor<FingpayTransaction> txnCaptor = ArgumentCaptor.forClass(FingpayTransaction.class);
        verify(txnRepo).save(txnCaptor.capture());
        String requestPayload = txnCaptor.getValue().getRequest();
        assertTrue(requestPayload.contains("\"txnOtpRequestId\":\"FP20260617000123\""),
                "Final CW payload must include txnOtpRequestId=fpTransactionId");
    }
}
