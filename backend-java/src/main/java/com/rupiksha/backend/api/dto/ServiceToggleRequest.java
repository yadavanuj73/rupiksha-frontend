package com.rupiksha.backend.api.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.rupiksha.backend.domain.ServiceType;
import jakarta.validation.constraints.NotNull;
import lombok.Data;
import lombok.ToString;

import java.util.UUID;

@Data
@ToString(exclude = "pin")
@JsonIgnoreProperties(ignoreUnknown = true)
public class ServiceToggleRequest {
    private UUID userId;

    @NotNull
    private ServiceType serviceType;

    @NotNull
    private Boolean enable;

    private String remarks;

    private String pin;
}
