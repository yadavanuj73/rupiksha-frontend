package com.rupiksha.backend.api;

import com.rupiksha.backend.api.dto.PgWalletDtos;
import com.rupiksha.backend.security.JwtPrincipal;
import com.rupiksha.backend.service.PgWalletService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Slf4j
@RestController
@RequestMapping("/api/v1/pg-wallet")
@RequiredArgsConstructor
public class PgWalletController {

    private final PgWalletService pgWalletService;

    private UUID getPrincipalId(Authentication auth) {
        if (auth == null || !(auth.getPrincipal() instanceof JwtPrincipal principal)) {
            throw new AccessDeniedException("Authentication required");
        }
        return UUID.fromString(principal.userId());
    }

    private String getClientIp(HttpServletRequest request) {
        String ip = request.getHeader("X-Forwarded-For");
        if (ip == null || ip.isBlank()) {
            ip = request.getRemoteAddr();
        }
        return ip;
    }

    @GetMapping("/my-balance")
    public ResponseEntity<PgWalletDtos.PgWalletBalanceResponse> getMyBalance(Authentication auth) {
        UUID userId = getPrincipalId(auth);
        return ResponseEntity.ok(pgWalletService.getBalance(userId));
    }

    @PostMapping("/add-money/create-order")
    public ResponseEntity<PgWalletDtos.CreateAddMoneyOrderResponse> createAddMoneyOrder(
            @Valid @RequestBody PgWalletDtos.CreateAddMoneyOrderRequest request,
            Authentication auth,
            HttpServletRequest servletRequest) {
        UUID userId = getPrincipalId(auth);
        String ip = getClientIp(servletRequest);
        return ResponseEntity.ok(pgWalletService.createAddMoneyOrder(userId, request.amount(), ip));
    }

    @PostMapping("/add-money/verify")
    public ResponseEntity<PgWalletDtos.VerifyAddMoneyResponse> verifyAddMoneyPayment(
            @Valid @RequestBody PgWalletDtos.VerifyAddMoneyRequest request,
            Authentication auth,
            HttpServletRequest servletRequest) {
        UUID userId = getPrincipalId(auth);
        String ip = getClientIp(servletRequest);
        return ResponseEntity.ok(pgWalletService.verifyAddMoneyPayment(userId, request, ip));
    }

    @PostMapping("/add-money/cancel")
    public ResponseEntity<Map<String, Object>> cancelAddMoneyOrder(
            @Valid @RequestBody PgWalletDtos.CancelAddMoneyOrderRequest request,
            Authentication auth) {
        UUID userId = getPrincipalId(auth);
        pgWalletService.cancelAddMoneyOrder(userId, request.razorpayOrderId(), request.reason());
        return ResponseEntity.ok(Map.of("success", true, "message", "Order cancelled"));
    }

    @PostMapping("/webhook")
    @ResponseStatus(HttpStatus.OK)
    public Map<String, Object> handleWebhook(
            @RequestBody String rawPayload,
            @RequestHeader Map<String, String> headers,
            HttpServletRequest servletRequest) {
        pgWalletService.handleRazorpayWebhook(rawPayload, headers, getClientIp(servletRequest));
        return Map.of("success", true, "message", "Webhook processed");
    }

    @GetMapping("/history")
    public ResponseEntity<Map<String, Object>> getMyHistory(
            Authentication auth,
            @RequestParam(required = false) String entryType,
            @RequestParam(required = false) String source,
            @RequestParam(required = false) String status,
            @RequestParam(required = false) String search,
            @RequestParam(required = false) String startDate,
            @RequestParam(required = false) String endDate,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "15") int size) {

        UUID userId = getPrincipalId(auth);
        int safeSize = Math.min(Math.max(size, 1), 100);
        Pageable pageable = PageRequest.of(Math.max(page, 0), safeSize, Sort.by(Sort.Direction.DESC, "createdAt"));

        Page<PgWalletDtos.PgWalletHistoryEntryResponse> result = pgWalletService.getHistory(
                userId, entryType, source, status, search, startDate, endDate, pageable);

        Map<String, Object> resp = new HashMap<>();
        resp.put("success", true);
        resp.put("content", result.getContent());
        resp.put("page", result.getNumber());
        resp.put("size", result.getSize());
        resp.put("totalElements", result.getTotalElements());
        resp.put("totalPages", result.getTotalPages());
        return ResponseEntity.ok(resp);
    }

    @GetMapping("/admin/wallets")
    @PreAuthorize("hasRole('ADMIN')")
    public ResponseEntity<Map<String, Object>> getAdminWallets() {
        List<PgWalletDtos.AdminPgWalletSummaryResponse> wallets = pgWalletService.getAdminWalletsList();
        return ResponseEntity.ok(Map.of("success", true, "wallets", wallets));
    }

    @GetMapping("/admin/history")
    @PreAuthorize("hasRole('ADMIN')")
    public ResponseEntity<Map<String, Object>> getAdminHistory(
            @RequestParam(required = false) String userId,
            @RequestParam(required = false) String entryType,
            @RequestParam(required = false) String source,
            @RequestParam(required = false) String status,
            @RequestParam(required = false) String search,
            @RequestParam(required = false) String startDate,
            @RequestParam(required = false) String endDate,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {

        UUID targetUserId = (userId != null && !userId.isBlank()) ? UUID.fromString(userId.trim()) : null;
        int safeSize = Math.min(Math.max(size, 1), 100);
        Pageable pageable = PageRequest.of(Math.max(page, 0), safeSize, Sort.by(Sort.Direction.DESC, "createdAt"));

        Page<PgWalletDtos.PgWalletHistoryEntryResponse> result = pgWalletService.getAdminHistory(
                targetUserId, entryType, source, status, search, startDate, endDate, pageable);

        Map<String, Object> resp = new HashMap<>();
        resp.put("success", true);
        resp.put("content", result.getContent());
        resp.put("page", result.getNumber());
        resp.put("size", result.getSize());
        resp.put("totalElements", result.getTotalElements());
        resp.put("totalPages", result.getTotalPages());
        return ResponseEntity.ok(resp);
    }
}
