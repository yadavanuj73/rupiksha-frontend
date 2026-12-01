package com.rupiksha.backend.service.impl;

import com.rupiksha.backend.api.dto.ServiceToggleRequest;
import com.rupiksha.backend.api.dto.UserServiceDTO;
import com.rupiksha.backend.domain.*;
import com.rupiksha.backend.exception.AdminWalletPinLockedException;
import com.rupiksha.backend.exception.AdminWalletPinSecretUnavailableException;
import com.rupiksha.backend.exception.AdminWalletPinValidationException;
import com.rupiksha.backend.repository.*;
import com.rupiksha.backend.security.JwtPrincipal;
import com.rupiksha.backend.service.HierarchyService;
import com.rupiksha.backend.service.MemberManagementService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class MemberServicePinSecurityTest {

    @Mock
    private UserRepository userRepository;
    @Mock
    private UserServiceRepository userServiceRepository;
    @Mock
    private WalletRepository walletRepository;
    @Mock
    private TxnRepository txnRepository;
    @Mock
    private HierarchyService hierarchyService;
    @Mock
    private AdminWalletPinSecurityStateRepository securityStateRepository;
    @Mock
    private AdminWalletPinIpStateRepository ipStateRepository;
    @Mock
    private AdminWalletPinAuditLogRepository auditLogRepository;

    private AdminWalletActionPinServiceImpl pinService;
    private MemberManagementService memberManagementService;

    private UUID adminId;
    private UUID targetUserId;
    private UUID retailerCallerId;
    private User adminUser;
    private User targetUser;
    private User retailerCaller;
    private JwtPrincipal adminPrincipal;
    private JwtPrincipal retailerPrincipal;
    private AdminWalletPinSecurityState securityState;
    private AdminWalletPinIpState ipState;
    private UserService aepsService;

    @BeforeEach
    void setUp() {
        pinService = new AdminWalletActionPinServiceImpl(
                securityStateRepository,
                ipStateRepository,
                auditLogRepository
        );
        ReflectionTestUtils.setField(pinService, "configuredPinProperty", "852963");

        memberManagementService = new MemberManagementService(
                userRepository,
                userServiceRepository,
                walletRepository,
                txnRepository,
                hierarchyService,
                pinService,
                auditLogRepository
        );

        adminId = UUID.randomUUID();
        targetUserId = UUID.randomUUID();
        retailerCallerId = UUID.randomUUID();

        Role adminRole = new Role();
        adminRole.setName(RoleName.ADMIN);

        Role retailerRole = new Role();
        retailerRole.setName(RoleName.RETAILER);

        adminUser = new User();
        adminUser.setId(adminId);
        adminUser.setUsername("admin_master");
        adminUser.setStatus(UserStatus.ACTIVE);
        adminUser.setRoles(Set.of(adminRole));

        targetUser = new User();
        targetUser.setId(targetUserId);
        targetUser.setUsername("sattendra_kumar");
        targetUser.setFullName("Sattendra Kumar");
        targetUser.setStatus(UserStatus.ACTIVE);
        targetUser.setRoles(Set.of(retailerRole));

        retailerCaller = new User();
        retailerCaller.setId(retailerCallerId);
        retailerCaller.setUsername("retailer_user");
        retailerCaller.setStatus(UserStatus.ACTIVE);
        retailerCaller.setRoles(Set.of(retailerRole));

        adminPrincipal = new JwtPrincipal(adminId.toString(), "admin_master", List.of("ADMIN"));
        retailerPrincipal = new JwtPrincipal(retailerCallerId.toString(), "retailer_user", List.of("RETAILER"));

        securityState = new AdminWalletPinSecurityState();
        securityState.setAdminUserId(adminId);
        securityState.setAdminUsername("admin_master");
        securityState.setConsecutiveFailedAttempts(0);
        securityState.setTotalFailedAttempts(0);
        securityState.setLockoutCount(0);

        ipState = new AdminWalletPinIpState();
        ipState.setIpAddress("10.0.0.5");
        ipState.setFailedAttempts(0);

        aepsService = new UserService();
        aepsService.setId(UUID.randomUUID());
        aepsService.setUser(targetUser);
        aepsService.setServiceType(ServiceType.AEPS);
        aepsService.setIsEnabled(false);

        when(userRepository.findById(adminId)).thenReturn(Optional.of(adminUser));
        when(userRepository.findById(targetUserId)).thenReturn(Optional.of(targetUser));
        when(userRepository.findById(retailerCallerId)).thenReturn(Optional.of(retailerCaller));

        when(securityStateRepository.findByAdminUserIdForUpdate(adminId)).thenReturn(Optional.of(securityState));
        when(securityStateRepository.saveAndFlush(any(AdminWalletPinSecurityState.class))).thenAnswer(i -> i.getArgument(0));
        when(ipStateRepository.findByIdForUpdate(anyString())).thenReturn(Optional.of(ipState));
        when(ipStateRepository.saveAndFlush(any(AdminWalletPinIpState.class))).thenAnswer(i -> i.getArgument(0));
        when(auditLogRepository.saveAndFlush(any(AdminWalletPinAuditLog.class))).thenAnswer(i -> i.getArgument(0));
        when(auditLogRepository.existsByCorrelationIdAndOutcome(anyString(), any())).thenReturn(false);

        when(userServiceRepository.findByUserIdAndServiceTypeForUpdate(targetUserId, ServiceType.AEPS))
                .thenReturn(Optional.of(aepsService));
        when(userServiceRepository.saveAndFlush(any(UserService.class))).thenAnswer(i -> i.getArgument(0));
    }

    @Test
    @DisplayName("Correct PIN enables a disabled service and records full non-sensitive audit metadata")
    void correctPinEnablesDisabledService() {
        ServiceToggleRequest req = new ServiceToggleRequest();
        req.setServiceType(ServiceType.AEPS);
        req.setEnable(true);
        req.setRemarks("Approved AEPS banking");

        UserServiceDTO dto = memberManagementService.toggleUserService(
                targetUserId, req, adminPrincipal, "852963", "10.0.0.5", "JUnit", "corr-enable-1"
        );

        assertNotNull(dto);
        assertEquals(ServiceType.AEPS, dto.getServiceType());
        assertTrue(dto.getIsEnabled());
        assertEquals("admin_master", dto.getEnabledBy());
        verify(userServiceRepository, times(1)).saveAndFlush(aepsService);

        ArgumentCaptor<AdminWalletPinAuditLog> logCaptor = ArgumentCaptor.forClass(AdminWalletPinAuditLog.class);
        verify(auditLogRepository, atLeastOnce()).saveAndFlush(logCaptor.capture());

        boolean hasCompleted = logCaptor.getAllValues().stream().anyMatch(log ->
                log.getOutcome() == AdminWalletPinAuditOutcome.OPERATION_COMPLETED
                        && log.getOperationType() == AdminWalletOperationType.ENABLE_USER_SERVICE
                        && adminId.equals(log.getAdminUserId())
                        && targetUserId.equals(log.getTargetUserId())
                        && log.getMetadata() != null
                        && log.getMetadata().contains("serviceType=AEPS")
                        && log.getMetadata().contains("previousStatus=DISABLED")
                        && log.getMetadata().contains("newStatus=ENABLED")
        );
        assertTrue(hasCompleted);

        // Verify plaintext PIN is never persisted in any audit log field
        for (AdminWalletPinAuditLog entry : logCaptor.getAllValues()) {
            assertFalse(String.valueOf(entry.getMetadata()).contains("852963"));
            assertFalse(String.valueOf(entry.getFailureReason()).contains("852963"));
        }
    }

    @Test
    @DisplayName("Correct PIN disables an enabled service independently")
    void correctPinDisablesEnabledService() {
        aepsService.setIsEnabled(true);
        ServiceToggleRequest req = new ServiceToggleRequest();
        req.setServiceType(ServiceType.AEPS);
        req.setEnable(false);
        req.setRemarks("Compliance hold");

        UserServiceDTO dto = memberManagementService.toggleUserService(
                targetUserId, req, adminPrincipal, "852963", "10.0.0.5", "JUnit", "corr-disable-1"
        );

        assertFalse(dto.getIsEnabled());
        assertEquals("admin_master", dto.getDisabledBy());
        verify(userServiceRepository, times(1)).saveAndFlush(aepsService);
    }

    @Test
    @DisplayName("Incorrect PIN rejects operation, increments failed attempts, and leaves service unchanged")
    void incorrectPinRejectedWithoutUpdatingService() {
        ServiceToggleRequest req = new ServiceToggleRequest();
        req.setServiceType(ServiceType.AEPS);
        req.setEnable(true);

        assertThrows(AdminWalletPinValidationException.class, () ->
                memberManagementService.toggleUserService(
                        targetUserId, req, adminPrincipal, "111111", "10.0.0.5", "JUnit", "corr-bad-pin"
                ));

        assertFalse(aepsService.getIsEnabled());
        assertEquals(1, securityState.getConsecutiveFailedAttempts());
        verify(userServiceRepository, never()).saveAndFlush(any());
        verify(userServiceRepository, never()).save(any());
    }

    @Test
    @DisplayName("Missing or empty PIN rejected before touching service state")
    void missingOrEmptyPinRejected() {
        ServiceToggleRequest req = new ServiceToggleRequest();
        req.setServiceType(ServiceType.AEPS);
        req.setEnable(true);

        assertThrows(AdminWalletPinValidationException.class, () ->
                memberManagementService.toggleUserService(
                        targetUserId, req, adminPrincipal, null, "10.0.0.5", "JUnit", "corr-null"
                ));

        assertThrows(AdminWalletPinValidationException.class, () ->
                memberManagementService.toggleUserService(
                        targetUserId, req, adminPrincipal, "   ", "10.0.0.5", "JUnit", "corr-blank"
                ));

        verify(userServiceRepository, never()).saveAndFlush(any());
    }

    @Test
    @DisplayName("Service brute-force lockout shares Admin PIN state and blocks subsequent service AND wallet actions")
    void bruteForceLockoutAppliesAcrossServiceAndWalletOperations() {
        ServiceToggleRequest req = new ServiceToggleRequest();
        req.setServiceType(ServiceType.AEPS);
        req.setEnable(true);

        // 4 failed PIN attempts on service toggle
        for (int i = 0; i < 4; i++) {
            assertThrows(AdminWalletPinValidationException.class, () ->
                    memberManagementService.toggleUserService(
                            targetUserId, req, adminPrincipal, "999999", "10.0.0.5", "JUnit", "corr-bf-" + UUID.randomUUID()
                    ));
        }

        // 5th wrong attempt triggers shared account lockout
        assertThrows(AdminWalletPinLockedException.class, () ->
                memberManagementService.toggleUserService(
                        targetUserId, req, adminPrincipal, "999999", "10.0.0.5", "JUnit", "corr-bf-lock"
                ));

        assertNotNull(securityState.getLockedUntil());

        // Even with the CORRECT PIN, both service toggle and wallet operations are locked out
        assertThrows(AdminWalletPinLockedException.class, () ->
                memberManagementService.toggleUserService(
                        targetUserId, req, adminPrincipal, "852963", "10.0.0.5", "JUnit", "corr-after-lock"
                ));

        assertThrows(AdminWalletPinLockedException.class, () ->
                pinService.verifyActionPin(
                        adminId, "admin_master", AdminWalletOperationType.CREDIT_FUND,
                        targetUserId, "sattendra_kumar", BigDecimal.valueOf(100), null,
                        "852963", "10.0.0.5", "JUnit", "corr-wallet-after-lock"
                ));

        verify(userServiceRepository, never()).saveAndFlush(any());
    }

    @Test
    @DisplayName("Missing Google Cloud secret fails closed with 503 and does not alter service state")
    void missingSecretFailsClosed() {
        ReflectionTestUtils.setField(pinService, "configuredPinProperty", null);

        ServiceToggleRequest req = new ServiceToggleRequest();
        req.setServiceType(ServiceType.AEPS);
        req.setEnable(true);

        assertThrows(AdminWalletPinSecretUnavailableException.class, () ->
                memberManagementService.toggleUserService(
                        targetUserId, req, adminPrincipal, "852963", "10.0.0.5", "JUnit", "corr-503"
                ));

        verify(userServiceRepository, never()).saveAndFlush(any());
    }

    @Test
    @DisplayName("Rotating configured Admin PIN immediately applies to service toggles and invalidates old PIN")
    void pinRotationAppliesAutomaticallyToServiceManagement() {
        ReflectionTestUtils.setField(pinService, "configuredPinProperty", "147258");

        ServiceToggleRequest req = new ServiceToggleRequest();
        req.setServiceType(ServiceType.AEPS);
        req.setEnable(true);

        // Old PIN rejected
        assertThrows(AdminWalletPinValidationException.class, () ->
                memberManagementService.toggleUserService(
                        targetUserId, req, adminPrincipal, "852963", "10.0.0.5", "JUnit", "corr-rot-old"
                ));
        assertFalse(aepsService.getIsEnabled());

        // New rotated PIN succeeds
        UserServiceDTO dto = memberManagementService.toggleUserService(
                targetUserId, req, adminPrincipal, "147258", "10.0.0.5", "JUnit", "corr-rot-new"
        );
        assertTrue(dto.getIsEnabled());
    }

    @Test
    @DisplayName("Rejects duplicate/conflicting update when service is already in requested status")
    void rejectsDuplicateConflictingStateTransition() {
        aepsService.setIsEnabled(true);
        ServiceToggleRequest req = new ServiceToggleRequest();
        req.setServiceType(ServiceType.AEPS);
        req.setEnable(true);

        assertThrows(IllegalStateException.class, () ->
                memberManagementService.toggleUserService(
                        targetUserId, req, adminPrincipal, "852963", "10.0.0.5", "JUnit", "corr-dup-state"
                ));

        verify(userServiceRepository, never()).saveAndFlush(any());
    }

    @Test
    @DisplayName("Rejects replayed authorization request sharing same idempotency correlation ID")
    void rejectsReplayedCorrelationRequest() {
        when(auditLogRepository.existsByCorrelationIdAndOutcome("corr-replay-1", AdminWalletPinAuditOutcome.OPERATION_COMPLETED))
                .thenReturn(true);

        ServiceToggleRequest req = new ServiceToggleRequest();
        req.setServiceType(ServiceType.AEPS);
        req.setEnable(true);

        assertThrows(IllegalStateException.class, () ->
                memberManagementService.toggleUserService(
                        targetUserId, req, adminPrincipal, "852963", "10.0.0.5", "JUnit", "corr-replay-1"
                ));

        verify(userServiceRepository, never()).saveAndFlush(any());
    }

    @Test
    @DisplayName("Rejects mismatched target userId between path and payload and rejects service owned by different user")
    void rejectsTargetUserMismatchAndWrongServiceOwnership() {
        ServiceToggleRequest mismatchReq = new ServiceToggleRequest();
        mismatchReq.setUserId(UUID.randomUUID());
        mismatchReq.setServiceType(ServiceType.AEPS);
        mismatchReq.setEnable(true);

        assertThrows(IllegalArgumentException.class, () ->
                memberManagementService.toggleUserService(
                        targetUserId, mismatchReq, adminPrincipal, "852963", "10.0.0.5", "JUnit", "corr-mismatch"
                ));

        // Service belongs to another user in DB
        User someoneElse = new User();
        someoneElse.setId(UUID.randomUUID());
        aepsService.setUser(someoneElse);

        ServiceToggleRequest validReq = new ServiceToggleRequest();
        validReq.setServiceType(ServiceType.AEPS);
        validReq.setEnable(true);

        assertThrows(IllegalStateException.class, () ->
                memberManagementService.toggleUserService(
                        targetUserId, validReq, adminPrincipal, "852963", "10.0.0.5", "JUnit", "corr-owner"
                ));
        verify(userServiceRepository, never()).saveAndFlush(any());
    }

    @Test
    @DisplayName("Non-admin principal or non-admin database user is denied before any PIN/service logic")
    void nonAdminDenied() {
        ServiceToggleRequest req = new ServiceToggleRequest();
        req.setServiceType(ServiceType.AEPS);
        req.setEnable(true);

        assertThrows(AccessDeniedException.class, () ->
                memberManagementService.toggleUserService(
                        targetUserId, req, retailerPrincipal, "852963", "10.0.0.5", "JUnit", "corr-nonadmin"
                ));

        // Even if JWT claim was spoofed as ADMIN, DB role check rejects
        JwtPrincipal spoofedPrincipal = new JwtPrincipal(retailerCallerId.toString(), "retailer_user", List.of("ADMIN"));
        assertThrows(AccessDeniedException.class, () ->
                memberManagementService.toggleUserService(
                        targetUserId, req, spoofedPrincipal, "852963", "10.0.0.5", "JUnit", "corr-spoof"
                ));

        verify(userServiceRepository, never()).saveAndFlush(any());
    }

    @Test
    @DisplayName("Database persistence failure records failure audit event and propagates error accurately")
    void databaseFailureRecordedAndPropagated() {
        when(userServiceRepository.saveAndFlush(any())).thenThrow(new RuntimeException("Simulated DB write failure"));

        ServiceToggleRequest req = new ServiceToggleRequest();
        req.setServiceType(ServiceType.AEPS);
        req.setEnable(true);

        assertThrows(RuntimeException.class, () ->
                memberManagementService.toggleUserService(
                        targetUserId, req, adminPrincipal, "852963", "10.0.0.5", "JUnit", "corr-db-fail"
                ));

        verify(auditLogRepository, atLeastOnce()).saveAndFlush(argThat(log ->
                log.getOutcome() == AdminWalletPinAuditOutcome.OPERATION_FAILED
                        && log.getOperationType() == AdminWalletOperationType.ENABLE_USER_SERVICE
        ));
    }
}
