package com.rupiksha.backend.api;

import com.rupiksha.backend.api.dto.ServiceToggleRequest;
import com.rupiksha.backend.api.dto.UserServiceDTO;
import com.rupiksha.backend.domain.Role;
import com.rupiksha.backend.domain.RoleName;
import com.rupiksha.backend.domain.ServiceType;
import com.rupiksha.backend.domain.User;
import com.rupiksha.backend.exception.AdminWalletPinLockedException;
import com.rupiksha.backend.exception.AdminWalletPinSecretUnavailableException;
import com.rupiksha.backend.exception.AdminWalletPinValidationException;
import com.rupiksha.backend.repository.RoleRepository;
import com.rupiksha.backend.repository.UserRepository;
import com.rupiksha.backend.repository.UserServiceRepository;
import com.rupiksha.backend.repository.WalletRepository;
import com.rupiksha.backend.security.JwtPrincipal;
import com.rupiksha.backend.security.JwtService;
import com.rupiksha.backend.service.HierarchyService;
import com.rupiksha.backend.service.MemberManagementService;
import jakarta.servlet.http.HttpServletRequest;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.http.MediaType;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.method.annotation.AuthenticationPrincipalArgumentResolver;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.lang.reflect.Method;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class AdminServiceManagementPinSecurityTest {

    @Mock
    private MemberManagementService memberManagementService;
    @Mock
    private UserRepository userRepository;
    @Mock
    private RoleRepository roleRepository;
    @Mock
    private PasswordEncoder passwordEncoder;
    @Mock
    private JwtService jwtService;
    @Mock
    private WalletRepository walletRepository;
    @Mock
    private UserServiceRepository userServiceRepository;
    @Mock
    private HierarchyService hierarchyService;

    private MockMvc memberMvc;
    private MockMvc adminMvc;
    private UUID adminId;
    private UUID targetUserId;
    private JwtPrincipal adminPrincipal;

    @BeforeEach
    void setUp() {
        adminId = UUID.randomUUID();
        targetUserId = UUID.randomUUID();
        adminPrincipal = new JwtPrincipal(adminId.toString(), "admin_master", List.of("ADMIN"));

        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(adminPrincipal, null, List.of())
        );

        AdminMemberController adminMemberController = new AdminMemberController(memberManagementService);
        AdminController adminController = new AdminController(
                userRepository,
                roleRepository,
                passwordEncoder,
                jwtService,
                walletRepository,
                userServiceRepository,
                hierarchyService,
                memberManagementService,
                null
        );

        memberMvc = MockMvcBuilders.standaloneSetup(adminMemberController)
                .setControllerAdvice(new GlobalExceptionHandler())
                .setCustomArgumentResolvers(new AuthenticationPrincipalArgumentResolver())
                .build();

        adminMvc = MockMvcBuilders.standaloneSetup(adminController)
                .setControllerAdvice(new GlobalExceptionHandler())
                .setCustomArgumentResolvers(new AuthenticationPrincipalArgumentResolver())
                .build();

        User target = new User();
        target.setId(targetUserId);
        target.setUsername("sattendra");
        Role r = new Role();
        r.setName(RoleName.RETAILER);
        target.setRoles(Set.of(r));
        when(userRepository.findById(targetUserId)).thenReturn(Optional.of(target));
    }

    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
    }

    @Test
    @DisplayName("Both service toggle controller endpoints require strictly ADMIN role via @PreAuthorize")
    void controllerEndpointsStrictlyRequireAdminRole() throws NoSuchMethodException {
        Method m1 = AdminMemberController.class.getMethod(
                "toggleUserService", UUID.class, ServiceToggleRequest.class, JwtPrincipal.class, HttpServletRequest.class);
        Method m2 = AdminController.class.getMethod(
                "toggleUserServiceAdmin", String.class, Map.class, JwtPrincipal.class, HttpServletRequest.class);

        PreAuthorize ann1 = m1.getAnnotation(PreAuthorize.class);
        PreAuthorize ann2 = m2.getAnnotation(PreAuthorize.class);

        assertThat(ann1).isNotNull();
        assertThat(ann1.value()).isEqualTo("hasRole('ADMIN')");
        assertThat(ann2).isNotNull();
        assertThat(ann2.value()).isEqualTo("hasRole('ADMIN')");
    }

    @Test
    @DisplayName("Bypass attempt: POST /admin/members/{userId}/services/toggle without PIN returns HTTP 400")
    void memberToggleWithoutPinRejected() throws Exception {
        when(memberManagementService.toggleUserService(
                eq(targetUserId), any(), eq(adminPrincipal), isNull(), any(), any(), any()))
                .thenThrow(new AdminWalletPinValidationException("Admin transaction PIN is required."));

        memberMvc.perform(post("/api/v1/admin/members/" + targetUserId + "/services/toggle")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"serviceType\":\"AEPS\",\"enable\":true,\"verified\":true}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.success").value(false))
                .andExpect(jsonPath("$.code").value("INVALID_ADMIN_WALLET_PIN"));
    }

    @Test
    @DisplayName("Bypass attempt: Sending PIN in URL query string instead of header/body returns HTTP 400")
    void queryParamPinIgnoredAndRejected() throws Exception {
        when(memberManagementService.toggleUserService(
                eq(targetUserId), any(), eq(adminPrincipal), isNull(), any(), any(), any()))
                .thenThrow(new AdminWalletPinValidationException("Admin transaction PIN is required."));

        memberMvc.perform(post("/api/v1/admin/members/" + targetUserId + "/services/toggle?pin=852963")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"serviceType\":\"AEPS\",\"enable\":false}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_ADMIN_WALLET_PIN"));
    }

    @Test
    @DisplayName("Bypass attempt: Legacy /api/v1/admin/users/{id}/services/toggle delegates to PIN-verified service")
    void legacyAdminControllerEndpointAlsoEnforcesPin() throws Exception {
        when(memberManagementService.toggleUserService(
                eq(targetUserId), any(), eq(adminPrincipal), isNull(), any(), any(), any()))
                .thenThrow(new AdminWalletPinValidationException("Admin transaction PIN is required."));

        adminMvc.perform(post("/api/v1/admin/users/" + targetUserId + "/services/toggle")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"serviceType\":\"AEPS\",\"enable\":true,\"verified\":true}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_ADMIN_WALLET_PIN"));
    }

    @Test
    @DisplayName("Brute force lockout returns HTTP 429 on service toggle")
    void lockoutReturns429() throws Exception {
        when(memberManagementService.toggleUserService(
                eq(targetUserId), any(), eq(adminPrincipal), eq("000000"), any(), any(), any()))
                .thenThrow(new AdminWalletPinLockedException("Account temporarily locked due to multiple failed PIN attempts."));

        memberMvc.perform(post("/api/v1/admin/members/" + targetUserId + "/services/toggle")
                        .header("X-Admin-PIN", "000000")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"serviceType\":\"PAYOUT\",\"enable\":false}"))
                .andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.code").value("ADMIN_WALLET_PIN_LOCKED"));
    }

    @Test
    @DisplayName("Unavailable secret returns HTTP 503 fail-closed on service toggle")
    void unavailableSecretReturns503() throws Exception {
        when(memberManagementService.toggleUserService(
                eq(targetUserId), any(), eq(adminPrincipal), eq("852963"), any(), any(), any()))
                .thenThrow(new AdminWalletPinSecretUnavailableException("Admin transaction PIN service is currently unavailable."));

        memberMvc.perform(post("/api/v1/admin/members/" + targetUserId + "/services/toggle")
                        .header("X-Admin-PIN", "852963")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"serviceType\":\"BBPS\",\"enable\":true}"))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.code").value("PIN_SECRET_UNAVAILABLE"));
    }

    @Test
    @DisplayName("Non-admin execution denied with HTTP 403")
    void nonAdminForbidden() throws Exception {
        when(memberManagementService.toggleUserService(
                eq(targetUserId), any(), any(), any(), any(), any(), any()))
                .thenThrow(new AccessDeniedException("Access denied: only administrators can manage user services"));

        memberMvc.perform(post("/api/v1/admin/members/" + targetUserId + "/services/toggle")
                        .header("X-Admin-PIN", "852963")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"serviceType\":\"AEPS\",\"enable\":true}"))
                .andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("Valid X-Admin-PIN enables service and returns HTTP 200 with updated DTO")
    void validPinSucceedsAcrossBothControllers() throws Exception {
        UserServiceDTO dto = UserServiceDTO.builder()
                .id(UUID.randomUUID())
                .serviceType(ServiceType.AEPS)
                .isEnabled(true)
                .enabledBy("admin_master")
                .enabledAt(Instant.now())
                .build();

        when(memberManagementService.toggleUserService(
                eq(targetUserId), any(), eq(adminPrincipal), eq("852963"), any(), any(), any()))
                .thenReturn(dto);

        memberMvc.perform(post("/api/v1/admin/members/" + targetUserId + "/services/toggle")
                        .header("X-Admin-PIN", "852963")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"serviceType\":\"AEPS\",\"enable\":true,\"remarks\":\"Admin approved\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.serviceType").value("AEPS"))
                .andExpect(jsonPath("$.isEnabled").value(true));

        adminMvc.perform(post("/api/v1/admin/users/" + targetUserId + "/services/toggle")
                        .header("X-Admin-PIN", "852963")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"serviceType\":\"AEPS\",\"enable\":true}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.isEnabled").value(true));
    }
}
