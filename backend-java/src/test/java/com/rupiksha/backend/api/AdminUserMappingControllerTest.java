package com.rupiksha.backend.api;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import com.rupiksha.backend.api.dto.UserMappingDtos.*;
import com.rupiksha.backend.security.JwtPrincipal;
import com.rupiksha.backend.service.UserMappingService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.web.PageableHandlerMethodArgumentResolver;
import org.springframework.http.MediaType;
import org.springframework.http.converter.json.MappingJackson2HttpMessageConverter;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.method.annotation.AuthenticationPrincipalArgumentResolver;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@ExtendWith(MockitoExtension.class)
class AdminUserMappingControllerTest {

    private MockMvc mockMvc;

    @Mock
    private UserMappingService userMappingService;

    @InjectMocks
    private AdminUserMappingController controller;

    private ObjectMapper objectMapper;

    @BeforeEach
    void setUp() {
        objectMapper = new ObjectMapper();
        objectMapper.registerModule(new JavaTimeModule());
        objectMapper.disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS);

        mockMvc = MockMvcBuilders.standaloneSetup(controller)
                .setControllerAdvice(new GlobalExceptionHandler())
                .setMessageConverters(new MappingJackson2HttpMessageConverter(objectMapper))
                .setCustomArgumentResolvers(
                        new AuthenticationPrincipalArgumentResolver(),
                        new PageableHandlerMethodArgumentResolver()
                )
                .build();
    }

    @Test
    @DisplayName("GET /search-retailers - should return page of matching retailers")
    void testSearchRetailersEndpoint() throws Exception {
        UUID id = UUID.randomUUID();
        UserMappingSearchDto dto = UserMappingSearchDto.builder()
                .id(id)
                .fullName("Ramesh Retailer")
                .mobile("9876543210")
                .partyCode("RPRBR10001")
                .role("RETAILER")
                .status("ACTIVE")
                .build();

        PageRequest pageRequest = PageRequest.of(0, 10);
        when(userMappingService.searchRetailers(eq("9876543210"), any(Pageable.class)))
                .thenReturn(new PageImpl<>(List.of(dto), pageRequest, 1));

        mockMvc.perform(get("/api/v1/admin/user-mapping/search-retailers")
                        .param("query", "9876543210"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].fullName").value("Ramesh Retailer"))
                .andExpect(jsonPath("$.content[0].mobile").value("9876543210"))
                .andExpect(jsonPath("$.content[0].partyCode").value("RPRBR10001"));
    }

    @Test
    @DisplayName("POST /map - should map user and return response DTO")
    void testMapUserEndpoint() throws Exception {
        UUID retailerId = UUID.randomUUID();
        UUID distId = UUID.randomUUID();
        UUID mappingId = UUID.randomUUID();

        UserMappingRequest req = UserMappingRequest.builder()
                .retailerId(retailerId)
                .targetRole("DISTRIBUTOR")
                .targetParentId(distId)
                .reason("Assigning to regional distributor")
                .build();

        UserMappingResponseDto res = UserMappingResponseDto.builder()
                .mappingId(mappingId)
                .retailerId(retailerId)
                .retailerName("Ramesh Retailer")
                .parentRole("DISTRIBUTOR")
                .parentId(distId)
                .parentName("Dinesh Distributor")
                .message("Retailer mapped successfully under DISTRIBUTOR")
                .mappedAt(Instant.now())
                .build();

        when(userMappingService.mapUser(any(UserMappingRequest.class), any()))
                .thenReturn(res);

        mockMvc.perform(post("/api/v1/admin/user-mapping/map")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(req)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.parentRole").value("DISTRIBUTOR"))
                .andExpect(jsonPath("$.parentName").value("Dinesh Distributor"))
                .andExpect(jsonPath("$.retailerName").value("Ramesh Retailer"));
    }

    @Test
    @DisplayName("GET /list - should return paginated current mappings")
    void testGetCurrentMappingsListEndpoint() throws Exception {
        UUID id = UUID.randomUUID();
        UserMappingTableItemDto item = UserMappingTableItemDto.builder()
                .id(id)
                .retailerId(id)
                .retailerName("Ramesh Retailer")
                .partyCode("RPRBR10001")
                .mobile("9876543210")
                .mappedUnder("DISTRIBUTOR")
                .parentName("Dinesh Distributor")
                .status("ACTIVE")
                .active(true)
                .build();

        PageRequest pageRequest = PageRequest.of(0, 10);
        when(userMappingService.getCurrentMappingsList(any(), any(), any(Pageable.class)))
                .thenReturn(new PageImpl<>(List.of(item), pageRequest, 1));

        mockMvc.perform(get("/api/v1/admin/user-mapping/list")
                        .param("page", "0")
                        .param("size", "10"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].retailerName").value("Ramesh Retailer"))
                .andExpect(jsonPath("$.content[0].mappedUnder").value("DISTRIBUTOR"));
    }

    @Test
    @DisplayName("GET /history - should return paginated audit logs")
    void testGetMappingHistoryEndpoint() throws Exception {
        UUID mappingId = UUID.randomUUID();
        UserMappingHistoryDto history = UserMappingHistoryDto.builder()
                .mappingId(mappingId)
                .retailerName("Ramesh Retailer")
                .newParentRole("DISTRIBUTOR")
                .newParentName("Dinesh Distributor")
                .actionType("REMAPPING")
                .mappedByAdminUsername("admin")
                .status("ACTIVE")
                .build();

        PageRequest pageRequest = PageRequest.of(0, 10);
        when(userMappingService.getMappingHistory(any(), any(), any(Pageable.class)))
                .thenReturn(new PageImpl<>(List.of(history), pageRequest, 1));

        mockMvc.perform(get("/api/v1/admin/user-mapping/history")
                        .param("page", "0")
                        .param("size", "10"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].actionType").value("REMAPPING"))
                .andExpect(jsonPath("$.content[0].newParentRole").value("DISTRIBUTOR"));
    }

    @Test
    @DisplayName("GET /search-users - should support DISTRIBUTOR and SUPER_DISTRIBUTOR queries")
    void testSearchUsersByRoleEndpoint() throws Exception {
        UUID sdId = UUID.randomUUID();
        UserMappingSearchDto sdDto = UserMappingSearchDto.builder()
                .id(sdId)
                .fullName("Suresh SuperDistributor")
                .mobile("7777777777")
                .partyCode("RPSDBR30003")
                .role("SUPER_DISTRIBUTOR")
                .currentOwnerRole("ADMIN")
                .downlineDistributorCount(4L)
                .downlineRetailerCount(19L)
                .status("ACTIVE")
                .build();

        PageRequest pr = PageRequest.of(0, 10);
        when(userMappingService.searchUsersByRole(eq("SUPER_DISTRIBUTOR"), eq(sdId.toString()), any(Pageable.class)))
                .thenReturn(new PageImpl<>(List.of(sdDto), pr, 1));

        mockMvc.perform(get("/api/v1/admin/user-mapping/search-users")
                        .param("role", "SUPER_DISTRIBUTOR")
                        .param("query", sdId.toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].role").value("SUPER_DISTRIBUTOR"))
                .andExpect(jsonPath("$.content[0].downlineDistributorCount").value(4))
                .andExpect(jsonPath("$.content[0].downlineRetailerCount").value(19));
    }

    @Test
    @DisplayName("GET /search-employees - should return employees filtered by role and territory eligibility")
    void testSearchEmployeesEndpoint() throws Exception {
        UUID empId = UUID.randomUUID();
        UUID userId = UUID.randomUUID();
        EmployeeMappingSearchDto empDto = EmployeeMappingSearchDto.builder()
                .id(empId)
                .employeeCode("EMP-SH-BR01")
                .fullName("Bijay State Head")
                .employeeRole("STATE_HEADER")
                .roleDisplayName("State Head")
                .territoryLabel("Bihar")
                .territoryEligible(true)
                .eligibilityReason("Territory match: Patna, Bihar")
                .status("ACTIVE")
                .build();

        PageRequest pr = PageRequest.of(0, 25);
        when(userMappingService.searchEmployees(eq("Bijay"), eq("STATE_HEADER"), eq(userId), any(Pageable.class)))
                .thenReturn(new PageImpl<>(List.of(empDto), pr, 1));

        mockMvc.perform(get("/api/v1/admin/user-mapping/search-employees")
                        .param("query", "Bijay")
                        .param("employeeRole", "STATE_HEADER")
                        .param("userId", userId.toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].employeeCode").value("EMP-SH-BR01"))
                .andExpect(jsonPath("$.content[0].roleDisplayName").value("State Head"))
                .andExpect(jsonPath("$.content[0].territoryEligible").value(true));
    }

    @Test
    @DisplayName("POST /map (Employee) & GET /details - should return mapped employee details and downline counts")
    void testMapUserToEmployeeAndDetailsEndpoint() throws Exception {
        UUID sdId = UUID.randomUUID();
        UUID empId = UUID.randomUUID();
        UUID mappingId = UUID.randomUUID();
        JwtPrincipal adminPrincipal = new JwtPrincipal(UUID.randomUUID().toString(), "admin", List.of("ROLE_ADMIN"));
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(adminPrincipal, null, List.of())
        );

        try {
            UserMappingRequest req = UserMappingRequest.builder()
                    .userId(sdId)
                    .sourceRole("SUPER_DISTRIBUTOR")
                    .targetRole("EMPLOYEE")
                    .targetParentId(empId)
                    .reason("Assign under State Head")
                    .build();

            UserMappingResponseDto res = UserMappingResponseDto.builder()
                    .mappingId(mappingId)
                    .userId(sdId)
                    .userRole("SUPER_DISTRIBUTOR")
                    .userName("Suresh SuperDistributor")
                    .parentRole("EMPLOYEE")
                    .parentSubRole("State Head")
                    .parentId(empId)
                    .parentName("Bijay State Head")
                    .parentPartyCode("EMP-SH-BR01")
                    .downlinePreservedCount(12L)
                    .message("Super Distributor mapped successfully under EMPLOYEE")
                    .mappedAt(Instant.now())
                    .build();

            when(userMappingService.mapUser(any(UserMappingRequest.class), eq(adminPrincipal))).thenReturn(res);

            mockMvc.perform(post("/api/v1/admin/user-mapping/map")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(req)))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.userRole").value("SUPER_DISTRIBUTOR"))
                    .andExpect(jsonPath("$.parentRole").value("EMPLOYEE"))
                    .andExpect(jsonPath("$.parentSubRole").value("State Head"))
                    .andExpect(jsonPath("$.parentPartyCode").value("EMP-SH-BR01"))
                    .andExpect(jsonPath("$.downlinePreservedCount").value(12));

            UserMappingDetailDto detail = UserMappingDetailDto.builder()
                    .userId(sdId)
                    .userRole("SUPER_DISTRIBUTOR")
                    .retailerName("Suresh SuperDistributor")
                    .currentOwnerRole("EMPLOYEE")
                    .currentOwnerSubRole("State Head")
                    .currentOwnerName("Bijay State Head")
                    .assignedEmployeeCode("EMP-SH-BR01")
                    .downlineDistributorCount(3L)
                    .downlineRetailerCount(9L)
                    .build();
            when(userMappingService.getMappingDetails(sdId)).thenReturn(detail);

            mockMvc.perform(get("/api/v1/admin/user-mapping/details/" + sdId))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.assignedEmployeeCode").value("EMP-SH-BR01"))
                    .andExpect(jsonPath("$.downlineDistributorCount").value(3))
                    .andExpect(jsonPath("$.downlineRetailerCount").value(9));
        } finally {
            SecurityContextHolder.clearContext();
        }
    }

    @Test
    @DisplayName("RBAC & Validation Errors - should enforce @PreAuthorize ADMIN and return 400/403 cleanly")
    void testSecurityAndErrorResponses() throws Exception {
        PreAuthorize pre = AdminUserMappingController.class.getAnnotation(PreAuthorize.class);
        assertThat(pre).isNotNull();
        assertThat(pre.value()).isEqualTo("hasRole('ADMIN')");

        // 1. Validation error (missing targetRole) -> 400
        UserMappingRequest invalidReq = UserMappingRequest.builder()
                .userId(UUID.randomUUID())
                .targetRole("")
                .build();
        mockMvc.perform(post("/api/v1/admin/user-mapping/map")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(invalidReq)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.success").value(false));

        // 2. Unauthorized actor / AccessDeniedException -> 403
        UserMappingRequest req = UserMappingRequest.builder()
                .userId(UUID.randomUUID())
                .sourceRole("RETAILER")
                .targetRole("EMPLOYEE")
                .targetParentId(UUID.randomUUID())
                .build();
        doThrow(new AccessDeniedException("Only authorized Admin users can perform user mapping."))
                .when(userMappingService).mapUser(any(), any());

        mockMvc.perform(post("/api/v1/admin/user-mapping/map")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(req)))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.success").value(false));

        // 3. Invalid combination / IllegalArgumentException -> 400
        doThrow(new IllegalArgumentException("Invalid mapping combination: DISTRIBUTOR cannot be mapped under DISTRIBUTOR."))
                .when(userMappingService).mapUser(any(), any());

        mockMvc.perform(post("/api/v1/admin/user-mapping/map")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(req)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.success").value(false));
    }
}
