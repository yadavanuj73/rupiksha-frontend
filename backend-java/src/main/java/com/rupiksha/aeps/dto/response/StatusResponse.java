package com.rupiksha.aeps.dto.response;

import lombok.Builder;
import lombok.Data;

import java.math.BigDecimal;

@Data
@Builder
public class StatusResponse {
    private boolean onboarded;
    private boolean kycDone;
    private boolean bankEkycDone;
    private boolean aeps2faDone;
    private boolean ap2faDone;
    private String agentId;
    private String merchantId;
    private BigDecimal cwOtpThreshold;
}
