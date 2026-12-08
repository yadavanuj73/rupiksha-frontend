package com.rupiksha.aeps.provider.fingpay.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.rupiksha.aeps.provider.fingpay.dto.FingpayTxnOtpRequestDTO;
import com.rupiksha.aeps.provider.fingpay.dto.FingpayTxnOtpResponseDTO;
import com.rupiksha.aeps.provider.fingpay.entity.AepsKyc;
import com.rupiksha.aeps.provider.fingpay.entity.FingBank;
import com.rupiksha.aeps.provider.fingpay.entity.FingUser;
import com.rupiksha.aeps.provider.fingpay.repository.AepsKycRepository;
import com.rupiksha.aeps.provider.fingpay.repository.FingBankRepository;
import com.rupiksha.aeps.provider.fingpay.repository.FingUserRepository;
import com.rupiksha.aeps.provider.fingpay.util.FingpayEncryptionUtil;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Service;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestTemplate;

import javax.crypto.SecretKey;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

@Slf4j
@Service
@RequiredArgsConstructor
public class FingpayTxnOtpService {

    private final FingpayEncryptionUtil encryptionUtil;
    private final FingBankRepository bankRepo;
    private final AepsKycRepository aepsKycRepo;
    private final FingUserRepository userRepo;
    private final ObjectMapper objectMapper;
    private final RestTemplate restTemplate;

    @Value("${fingpay.otp.url:https://fingpayap.tapits.in/fpaepsservice/api/auth/merchant/send/otp}")
    private String otpUrl;

    @Value("${fingpay.device.imei:10068311}")
    private String defaultDeviceImei;

    @Value("${fingpay.supermerchant.id:1407}")
    private Integer superMerchantId;

    @Value("${fingpay.default-bank-iin:607152}")
    private String defaultBankIin;

    public String resolveBankIin(String bankSearch) {
        FingBank bank = null;
        if (bankSearch != null && !bankSearch.isBlank()) {
            String trimmed = bankSearch.trim();
            if (trimmed.matches("\\d+")) {
                try {
                    long bankIdLong = Long.parseLong(trimmed);
                    bank = bankRepo.findById(bankIdLong).orElse(null);
                } catch (Exception ignored) {}
                if (bank == null) {
                    bank = bankRepo.findAll().stream()
                            .filter(b -> b.getIinno() != null && b.getIinno().equals(trimmed))
                            .findFirst()
                            .orElse(null);
                }
            }
            if (bank == null) {
                String searchLower = trimmed.toLowerCase();
                bank = bankRepo.findAll().stream()
                        .filter(b -> b.getBankName() != null && (
                                b.getBankName().toLowerCase().equals(searchLower) ||
                                b.getBankName().toLowerCase().contains(searchLower) ||
                                searchLower.contains(b.getBankName().toLowerCase())
                        ))
                        .findFirst()
                        .orElse(null);
            }
        }
        if (bank != null && bank.getIinno() != null && !bank.getIinno().isBlank()) {
            return bank.getIinno().trim();
        }
        return (bankSearch != null && bankSearch.trim().matches("\\d{6}"))
                ? bankSearch.trim()
                : defaultBankIin;
    }

    public FingpayTxnOtpResponseDTO sendOtp(FingpayTxnOtpRequestDTO req) {
        String txnId = (req.getMerchantTransactionId() != null && !req.getMerchantTransactionId().isBlank())
                ? req.getMerchantTransactionId().trim()
                : "FPOTP" + UUID.randomUUID().toString().replace("-", "").substring(0, 14).toUpperCase();

        // Strict Scope: AEPS 1 Cash Withdrawal (CW) only
        boolean isCw = "CASH_WITHDRAWAL".equalsIgnoreCase(req.getServiceType()) ||
                "CW".equalsIgnoreCase(req.getServiceType());
        if (!isCw) {
            return FingpayTxnOtpResponseDTO.builder()
                    .status(false)
                    .message("Aadhaar OTP is only enabled for AEPS 1 Cash Withdrawal.")
                    .statusCode(10001L)
                    .merchantTxnId(txnId)
                    .build();
        }

        String iin = resolveBankIin(req.getBankId());

        try {
            // 1. Resolve merchant credentials (never fall back to hardcoded PINs)
            AepsKyc kyc = req.getUid() != null ? aepsKycRepo.findByUid(req.getUid()).orElse(null) : null;
            String merchantUserName = null;
            String rawPin = null;

            if (kyc != null) {
                if (kyc.getOutlet() != null && !kyc.getOutlet().isBlank()) {
                    merchantUserName = kyc.getOutlet().trim().toUpperCase();
                } else if (kyc.getMerchantId() != null && !kyc.getMerchantId().isBlank()) {
                    merchantUserName = kyc.getMerchantId().trim().toUpperCase();
                }
                if (kyc.getMpin() != null && !kyc.getMpin().isBlank()) {
                    rawPin = kyc.getMpin().trim();
                }
            }

            if ((rawPin == null || rawPin.isBlank()) && req.getUid() != null) {
                FingUser fu = userRepo.findById(req.getUid()).orElse(null);
                if (fu != null && fu.getPin() != null && !fu.getPin().isBlank()) {
                    rawPin = fu.getPin().trim();
                }
            }

            if (merchantUserName == null || merchantUserName.isBlank()) {
                merchantUserName = req.getMerchantUserName() != null ? req.getMerchantUserName().trim().toUpperCase() : null;
            }
            if (rawPin == null || rawPin.isBlank()) {
                rawPin = req.getMerchantPin() != null ? req.getMerchantPin().trim() : null;
            }

            if (merchantUserName == null || merchantUserName.isBlank() || rawPin == null || rawPin.isBlank()) {
                log.warn("Missing Fingpay merchant credentials for uid={}", req.getUid());
                return FingpayTxnOtpResponseDTO.builder()
                        .status(false)
                        .message("Merchant AEPS credentials are not configured. Please contact support.")
                        .statusCode(10001L)
                        .merchantTxnId(txnId)
                        .resolvedBankIin(iin)
                        .build();
            }

            if (superMerchantId == null || superMerchantId <= 0) {
                return FingpayTxnOtpResponseDTO.builder()
                        .status(false)
                        .message("Super merchant configuration is missing.")
                        .statusCode(10001L)
                        .merchantTxnId(txnId)
                        .resolvedBankIin(iin)
                        .build();
            }

            String transactionType = "CO";
            String serviceType = "CW";
            String defaultRemarks = "Cash withdrawal OTP request";

            // 2. Setup cardnumberORUID: populate ONLY the applicable identification fields
            Map<String, Object> cardOrUID = new LinkedHashMap<>();
            cardOrUID.put("nationalBankIdentificationNumber", iin);

            String cleanAadhaar = req.getAdhaarNumber() != null ? req.getAdhaarNumber().replaceAll("\\s+", "") : "";
            String cleanVid = req.getVirtualId() != null ? req.getVirtualId().replaceAll("\\s+", "") : "";
            boolean isVirtualId = cleanAadhaar.length() == 16 || !cleanVid.isBlank();

            if (isVirtualId) {
                String vid = !cleanVid.isBlank() ? cleanVid : cleanAadhaar;
                cardOrUID.put("indicatorforUID", "2");
                cardOrUID.put("virtualId", vid);
            } else {
                cardOrUID.put("indicatorforUID", "0");
                cardOrUID.put("adhaarNumber", cleanAadhaar);
            }

            // 3. Build Plain JSON Payload per official Fingpay OTP API spec
            Map<String, Object> payload = new LinkedHashMap<>();
            payload.put("transactionType", transactionType);
            payload.put("serviceType", serviceType);
            payload.put("mobileNumber", req.getMobileNumber());
            payload.put("latitude", req.getLatitude() != null ? req.getLatitude() : 28.6139);
            payload.put("longitude", req.getLongitude() != null ? req.getLongitude() : 77.2090);
            payload.put("requestRemarks", req.getRequestRemarks() != null && !req.getRequestRemarks().isBlank() ? req.getRequestRemarks() : defaultRemarks);
            payload.put("paymentType", "AEPS");
            payload.put("merchantTransactionId", txnId);
            payload.put("superMerchantId", superMerchantId);
            payload.put("merchantUserName", merchantUserName);
            payload.put("merchantPin", md5(rawPin));
            payload.put("transactionAmount", req.getTransactionAmount());
            payload.put("cardnumberORUID", cardOrUID);

            String plainJson = objectMapper.writeValueAsString(payload);
            log.info("Fingpay CW OTP Request: merchantTxnId={}, amount={}, bankIIN={}, txnType={}, srvType={}",
                    txnId, req.getTransactionAmount(), iin, transactionType, serviceType);

            // 4. Encrypt with AES-128 (BC), RSA/ECB/PKCS1Padding (BC) eskey, SHA-256 Base64 hash
            SecretKey sessionKey = encryptionUtil.generateSessionKey();
            String eskey = encryptionUtil.encryptSessionKey(sessionKey);
            String encryptedBody = encryptionUtil.encryptBody(plainJson, sessionKey);
            String hash = encryptionUtil.generateHash(plainJson);

            String activeImei = defaultDeviceImei;
            if (req.getDeviceId() != null && !req.getDeviceId().isBlank() &&
                    !req.getDeviceId().equalsIgnoreCase("unknown") &&
                    !req.getDeviceId().equalsIgnoreCase("WEB-SCANNER-001")) {
                activeImei = req.getDeviceId().trim();
            }

            // 5. Headers
            HttpHeaders headers = new HttpHeaders();
            headers.setContentType(MediaType.TEXT_PLAIN);
            headers.set("trnTimestamp", encryptionUtil.timestamp());
            headers.set("hash", hash);
            headers.set("deviceIMEI", activeImei);
            headers.set("eskey", eskey);

            // 6. API call to Fingpay OTP Endpoint
            HttpEntity<String> entity = new HttpEntity<>(encryptedBody, headers);
            ResponseEntity<String> httpResp = restTemplate.exchange(otpUrl, HttpMethod.POST, entity, String.class);

            // 7. Parse Response
            JsonNode root = objectMapper.readTree(httpResp.getBody());
            boolean status = root.path("status").asBoolean(false) ||
                    "true".equalsIgnoreCase(root.path("status").asText("")) ||
                    "SUCCESS".equalsIgnoreCase(root.path("status").asText(""));
            String message = root.path("message").asText("Unable to process request");
            String statusCodeText = root.path("statusCode").asText("");
            long statusCode = root.path("statusCode").asLong(status ? 10000L : 10001L);

            JsonNode data = root.path("data");
            String fpTransactionId = null;
            String merchantTxnId = txnId;
            String bankRRN = null;
            String responseCode = null;
            String bankResponseMessage = null;
            String transactionTimestamp = null;
            Double transactionAmount = req.getTransactionAmount();
            String transactionStatus = null;

            if (data != null && !data.isMissingNode() && !data.isNull()) {
                fpTransactionId = data.path("fpTransactionId").asText(null);
                merchantTxnId = data.path("merchantTxnId").asText(txnId);
                bankRRN = data.path("bankRRN").asText(null);
                responseCode = data.path("responseCode").asText(null);
                bankResponseMessage = data.path("bankResponseMessage").asText(null);
                transactionTimestamp = data.path("transactionTimestamp").asText(null);
                if (data.has("transactionAmount")) {
                    transactionAmount = data.path("transactionAmount").asDouble(req.getTransactionAmount());
                }
                transactionStatus = data.path("transactionStatus").asText(null);
            }

            boolean isOnusNotApplicable = statusCode == 10002L
                    || "AM114".equalsIgnoreCase(statusCodeText)
                    || "AM114".equalsIgnoreCase(responseCode)
                    || (message != null && message.toLowerCase().contains("otp is not applicable for onus"));

            if (isOnusNotApplicable) {
                log.info("Fingpay CW OTP not required for Onus bank: merchantTxnId={}, fpTransactionId={}, statusCode={}, responseCode={}",
                        merchantTxnId, fpTransactionId, statusCode, responseCode);
                return FingpayTxnOtpResponseDTO.builder()
                        .status(true)
                        .otpRequired(false)
                        .onusBypass(true)
                        .message(message != null && !message.isBlank() ? message : "OTP is not applicable for Onus transaction")
                        .statusCode(statusCode)
                        .fpTransactionId(fpTransactionId)
                        .merchantTxnId(merchantTxnId)
                        .responseCode(responseCode != null && !responseCode.isBlank() ? responseCode : "AM114")
                        .transactionAmount(transactionAmount)
                        .transactionType(serviceType)
                        .resolvedBankIin(iin)
                        .build();
            }

            if (status && fpTransactionId != null && !fpTransactionId.isBlank()) {
                log.info("Fingpay CW OTP generated successfully: fpTransactionId={}, merchantTxnId={}, statusCode={}",
                        fpTransactionId, merchantTxnId, statusCode);
                return FingpayTxnOtpResponseDTO.builder()
                        .status(true)
                        .otpRequired(true)
                        .onusBypass(false)
                        .message(message != null && !message.isBlank() ? message : "OTP sent to customer's Aadhaar-linked mobile number.")
                        .statusCode(statusCode)
                        .fpTransactionId(fpTransactionId)
                        .merchantTxnId(merchantTxnId)
                        .bankRRN(bankRRN)
                        .responseCode(responseCode)
                        .bankResponseMessage(bankResponseMessage)
                        .transactionTimestamp(transactionTimestamp)
                        .transactionAmount(transactionAmount)
                        .transactionStatus(transactionStatus)
                        .transactionType(serviceType)
                        .resolvedBankIin(iin)
                        .build();
            } else {
                log.warn("Fingpay CW OTP generation failed: merchantTxnId={}, statusCode={}, message={}",
                        merchantTxnId, statusCode, message);
                return FingpayTxnOtpResponseDTO.builder()
                        .status(false)
                        .message(message != null && !message.isBlank() ? message : "Failed to generate Aadhaar OTP for Cash Withdrawal.")
                        .statusCode(statusCode)
                        .fpTransactionId(fpTransactionId)
                        .merchantTxnId(merchantTxnId)
                        .responseCode(responseCode)
                        .resolvedBankIin(iin)
                        .build();
            }

        } catch (ResourceAccessException e) {
            log.error("Fingpay CW OTP request timed out or network error for merchantTxnId={}: {}", txnId, e.getMessage());
            return FingpayTxnOtpResponseDTO.builder()
                    .status(false)
                    .uncertain(true)
                    .message("OTP request timed out while contacting Fingpay. Please wait a moment before retrying.")
                    .statusCode(10001L)
                    .merchantTxnId(txnId)
                    .resolvedBankIin(iin)
                    .build();
        } catch (RestClientException e) {
            log.error("Fingpay CW OTP HTTP client error for merchantTxnId={}: {}", txnId, e.getMessage());
            return FingpayTxnOtpResponseDTO.builder()
                    .status(false)
                    .uncertain(true)
                    .message("Unable to confirm OTP delivery with Fingpay. Please try again.")
                    .statusCode(10001L)
                    .merchantTxnId(txnId)
                    .resolvedBankIin(iin)
                    .build();
        } catch (Exception e) {
            log.error("Fingpay CW OTP generation exception for merchantTxnId={}: {}", txnId, e.getMessage());
            return FingpayTxnOtpResponseDTO.builder()
                    .status(false)
                    .message("Failed to generate Aadhaar OTP. Please verify details and try again.")
                    .statusCode(10001L)
                    .merchantTxnId(txnId)
                    .resolvedBankIin(iin)
                    .build();
        }
    }

    private String md5(String input) throws Exception {
        MessageDigest md = MessageDigest.getInstance("MD5");
        byte[] hash = md.digest(input.getBytes(StandardCharsets.UTF_8));
        StringBuilder sb = new StringBuilder();
        for (byte b : hash) sb.append(String.format("%02x", b));
        return sb.toString();
    }
}
