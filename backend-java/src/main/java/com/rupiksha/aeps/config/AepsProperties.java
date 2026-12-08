package com.rupiksha.aeps.config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.util.HashMap;
import java.util.Map;

@Data
@Component
@ConfigurationProperties(prefix = "aeps")
public class AepsProperties {

    private String activeProvider = "levin";
    private Timeout timeout = new Timeout();
    private Retry retry = new Retry();
    private Map<String, ProviderConfig> providers = new HashMap<>();

    public BigDecimal getFingpayCwOtpThreshold() {
        ProviderConfig cfg = providers.get("fingpay");
        if (cfg != null && cfg.getCwOtpThreshold() != null && cfg.getCwOtpThreshold().compareTo(BigDecimal.ZERO) > 0) {
            return cfg.getCwOtpThreshold();
        }
        return new BigDecimal("4000");
    }

    public int getFingpayCwOtpPendingTimeoutSeconds() {
        ProviderConfig cfg = providers.get("fingpay");
        return (cfg != null && cfg.getCwOtpPendingTimeoutSeconds() > 0) ? cfg.getCwOtpPendingTimeoutSeconds() : 600;
    }

    public int getFingpayCwOtpRateLimitWindowSeconds() {
        ProviderConfig cfg = providers.get("fingpay");
        return (cfg != null && cfg.getCwOtpRateLimitWindowSeconds() > 0) ? cfg.getCwOtpRateLimitWindowSeconds() : 60;
    }

    public int getFingpayCwOtpRateLimitMaxRequests() {
        ProviderConfig cfg = providers.get("fingpay");
        return (cfg != null && cfg.getCwOtpRateLimitMaxRequests() > 0) ? cfg.getCwOtpRateLimitMaxRequests() : 3;
    }

    @Data
    public static class Timeout {
        private int connect = 30000;
        private int read = 30000;
    }

    @Data
    public static class Retry {
        private int maxAttempts = 3;
        private long backoffMs = 1000;
    }

    @Data
    public static class ProviderConfig {
        private String baseUrl;
        private String apiToken;
        private String userId;
        private String encryptionKey;
        private BigDecimal cwOtpThreshold = new BigDecimal("4000");
        private int cwOtpPendingTimeoutSeconds = 600;
        private int cwOtpRateLimitWindowSeconds = 60;
        private int cwOtpRateLimitMaxRequests = 3;
        private Map<String, String> additionalParams = new HashMap<>();
    }
}
