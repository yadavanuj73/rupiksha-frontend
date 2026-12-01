package com.rupiksha.backend.api;

import jakarta.servlet.http.HttpServletRequest;

/**
 * Shared HTTP request metadata and Admin Action PIN header resolver.
 * Never logs or exposes the resolved PIN value.
 */
public final class AdminPinRequestHelper {

    private AdminPinRequestHelper() {
    }

    /**
     * Resolves the 6-digit Admin PIN from secure headers (X-Admin-PIN / X-Admin-Wallet-Pin)
     * or falls back to the request body PIN field. Query parameters are intentionally ignored.
     */
    public static String resolveActionPin(HttpServletRequest request, String bodyPin) {
        if (request != null) {
            String pin = request.getHeader("X-Admin-PIN");
            if (pin == null || pin.isBlank()) {
                pin = request.getHeader("X-Admin-Wallet-Pin");
            }
            if (pin != null && !pin.isBlank()) {
                return pin.trim();
            }
        }
        return bodyPin != null ? bodyPin.trim() : null;
    }

    /**
     * Resolves the client IP address from reverse proxy headers or remote address.
     */
    public static String resolveClientIp(HttpServletRequest request) {
        if (request == null) {
            return "unknown";
        }
        String xff = request.getHeader("X-Forwarded-For");
        if (xff != null && !xff.isBlank()) {
            return xff.split(",")[0].trim();
        }
        String realIp = request.getHeader("X-Real-IP");
        if (realIp != null && !realIp.isBlank()) {
            return realIp.trim();
        }
        return request.getRemoteAddr() != null ? request.getRemoteAddr() : "unknown";
    }

    /**
     * Resolves a client-supplied idempotency or correlation identifier when provided.
     */
    public static String resolveCorrelationId(HttpServletRequest request) {
        if (request == null) {
            return null;
        }
        String key = request.getHeader("X-Idempotency-Key");
        if (key == null || key.isBlank()) {
            key = request.getHeader("X-Correlation-ID");
        }
        return (key != null && !key.isBlank()) ? key.trim() : null;
    }
}
