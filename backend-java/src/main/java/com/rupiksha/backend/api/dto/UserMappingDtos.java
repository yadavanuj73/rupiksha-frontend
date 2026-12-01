package com.rupiksha.backend.api.dto;

import jakarta.validation.constraints.NotBlank;
import lombok.*;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public class UserMappingDtos {

    @Getter
    @Setter
    @NoArgsConstructor
    @AllArgsConstructor
    @Builder
    public static class UserMappingSearchDto {
        private UUID id;
        private String username;
        private String fullName;
        private String mobile;
        private String partyCode;
        private String address;
        private String stateName;
        private String city;
        private String zoneName;
        private String currentOwnerName;
        private String currentOwnerPartyCode;
        private String currentOwnerRole;
        private String currentOwnerSubRole;
        private String currentOwnerTerritory;
        private UUID currentOwnerId;
        private UUID assignedEmployeeId;
        private String assignedEmployeeName;
        private String assignedEmployeeCode;
        private String assignedEmployeeRole;
        private Long downlineDistributorCount;
        private Long downlineRetailerCount;
        private String status;
        private String role;
    }

    @Getter
    @Setter
    @NoArgsConstructor
    @AllArgsConstructor
    @Builder
    public static class EmployeeMappingSearchDto {
        private UUID id;
        private String employeeCode;
        private String username;
        private String fullName;
        private String mobile;
        private String email;
        private String employeeRole;
        private String roleDisplayName;
        private String territoryLabel;
        private String status;
        private String reportingManagerName;
        private String reportingManagerCode;
        private List<EmployeeDtos.ScopeItem> scopes;
        private Boolean territoryEligible;
        private String eligibilityReason;
    }

    @Getter
    @Setter
    @NoArgsConstructor
    @AllArgsConstructor
    @Builder
    public static class UserMappingRequest {
        private UUID userId;

        private UUID retailerId;

        private String sourceRole;

        @NotBlank(message = "Target role is required (ADMIN, DISTRIBUTOR, SUPER_DISTRIBUTOR, EMPLOYEE)")
        private String targetRole;

        private UUID targetParentId;

        private String reason;
    }

    @Getter
    @Setter
    @NoArgsConstructor
    @AllArgsConstructor
    @Builder
    public static class UserMappingResponseDto {
        private UUID mappingId;
        private UUID userId;
        private String userRole;
        private String userName;
        private String userPartyCode;
        private String userMobile;
        private UUID retailerId;
        private String retailerName;
        private String retailerPartyCode;
        private String retailerMobile;
        private String parentRole;
        private String parentSubRole;
        private UUID parentId;
        private String parentName;
        private String parentPartyCode;
        private String parentTerritory;
        private Long downlinePreservedCount;
        private String message;
        private Instant mappedAt;
    }

    @Getter
    @Setter
    @NoArgsConstructor
    @AllArgsConstructor
    @Builder
    public static class UserMappingDetailDto {
        private UUID userId;
        private String userRole;
        private UUID retailerId;
        private String retailerName;
        private String partyCode;
        private String mobile;
        private String address;
        private String stateName;
        private String city;
        private String zoneName;
        private String status;
        private String currentOwnerRole;
        private String currentOwnerSubRole;
        private String currentOwnerTerritory;
        private UUID currentOwnerId;
        private String currentOwnerName;
        private String currentOwnerPartyCode;
        private String currentOwnerMobile;
        private UUID assignedEmployeeId;
        private String assignedEmployeeName;
        private String assignedEmployeeCode;
        private String assignedEmployeeRole;
        private Long downlineDistributorCount;
        private Long downlineRetailerCount;
        private Instant lastMappedAt;
        private String lastMappedByAdmin;
        private int mappingHistoryCount;
    }

    @Getter
    @Setter
    @NoArgsConstructor
    @AllArgsConstructor
    @Builder
    public static class UserMappingTableItemDto {
        private UUID id;
        private UUID userId;
        private String userRole;
        private UUID retailerId;
        private String retailerName;
        private String partyCode;
        private String mobile;
        private String address;
        private String mappedUnder;
        private String parentName;
        private String parentPartyCode;
        private Instant mappingDate;
        private String status;
        private boolean active;
    }

    @Getter
    @Setter
    @NoArgsConstructor
    @AllArgsConstructor
    @Builder
    public static class UserMappingHistoryDto {
        private UUID mappingId;
        private UUID userId;
        private String userRole;
        private String userName;
        private String userPartyCode;
        private String userMobile;
        private UUID retailerId;
        private String retailerName;
        private String retailerPartyCode;
        private String retailerMobile;
        private UUID previousParentId;
        private UUID previousParentEmployeeId;
        private String previousParentRole;
        private String previousParentSubRole;
        private String previousParentName;
        private String previousParentPartyCode;
        private UUID newParentId;
        private UUID newParentEmployeeId;
        private String newParentRole;
        private String newParentSubRole;
        private String newParentName;
        private String newParentPartyCode;
        private String actionType;
        private UUID mappedByAdminId;
        private String mappedByAdminUsername;
        private String reason;
        private String status;
        private Instant createdAt;
    }
}
