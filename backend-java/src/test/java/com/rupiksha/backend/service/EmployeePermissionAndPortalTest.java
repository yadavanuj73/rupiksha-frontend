package com.rupiksha.backend.service;

import com.rupiksha.aeps.entity.PayoutBeneficiary;
import com.rupiksha.aeps.repository.PayoutBeneficiaryRepository;
import com.rupiksha.backend.api.dto.EmployeeDtos;
import com.rupiksha.backend.domain.*;
import com.rupiksha.backend.repository.*;
import com.rupiksha.backend.security.JwtPrincipal;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class EmployeePermissionAndPortalTest {

    private EmployeeAuthService employeeAuthService;
    private EmployeePermissionRepository permissionRepository;
    private EmployeePermissionService permissionService;
    private EmployeeRepository employeeRepository;
    private EmployeeScopeRepository employeeScopeRepository;
    private UserRepository userRepository;
    private RoleRepository roleRepository;
    private WalletRepository walletRepository;
    private UserServiceRepository userServiceRepository;
    private PayoutBeneficiaryRepository payoutBeneficiaryRepository;
    private FundRequestRepository fundRequestRepository;
    private EmployeeScopeService scopeService;
    private EmployeeMetricsService metricsService;
    private EmployeeAuditService auditService;
    private EmployeePortalService portalService;

    private Employee stateHead;
    private JwtPrincipal empPrincipal;
    private EmployeeScope biharScope;
    private Role retailerRole;
    private Role distributorRole;

    @BeforeEach
    void setUp() {
        employeeAuthService = mock(EmployeeAuthService.class);
        permissionRepository = mock(EmployeePermissionRepository.class);
        permissionService = new EmployeePermissionService(permissionRepository);
        employeeRepository = mock(EmployeeRepository.class);
        employeeScopeRepository = mock(EmployeeScopeRepository.class);
        userRepository = mock(UserRepository.class);
        roleRepository = mock(RoleRepository.class);
        walletRepository = mock(WalletRepository.class);
        userServiceRepository = mock(UserServiceRepository.class);
        payoutBeneficiaryRepository = mock(PayoutBeneficiaryRepository.class);
        fundRequestRepository = mock(FundRequestRepository.class);
        scopeService = new EmployeeScopeService(employeeRepository, employeeScopeRepository);
        metricsService = mock(EmployeeMetricsService.class);
        auditService = mock(EmployeeAuditService.class);

        when(metricsService.computeDashboardOverview(any(), any(), any(), any(), anyBoolean(), anyBoolean()))
                .thenAnswer(inv -> {
                    boolean canViewTxn = inv.getArgument(4);
                    @SuppressWarnings("unchecked")
                    Set<String> allowedCats = inv.getArgument(1);
                    List<EmployeeDtos.ServiceCardStats> cards = List.of(
                            new EmployeeDtos.ServiceCardStats("AEPS", "AEPS Banking",
                                    canViewTxn && (allowedCats == null || allowedCats.contains("AEPS")),
                                    false, false, 0, BigDecimal.ZERO, BigDecimal.ZERO, 0, BigDecimal.ZERO, BigDecimal.ZERO,
                                    0, 0, 0, 0, BigDecimal.ZERO),
                            new EmployeeDtos.ServiceCardStats("PAYOUT", "Payout",
                                    canViewTxn && (allowedCats == null || allowedCats.contains("PAYOUT")),
                                    false, true, 0, BigDecimal.ZERO, BigDecimal.ZERO, 0, BigDecimal.ZERO, BigDecimal.ZERO,
                                    0, 0, 0, 0, BigDecimal.ZERO)
                    );
                    return new EmployeeMetricsService.DashboardOverviewResult(
                            new EmployeeMetricsService.MetricsResult(0, 0, 0, 0, BigDecimal.ZERO, List.of(), List.of(), List.of()),
                            cards, BigDecimal.ZERO, BigDecimal.ZERO
                    );
                });

        portalService = new EmployeePortalService(
                employeeAuthService,
                permissionService,
                scopeService,
                metricsService,
                auditService,
                employeeRepository,
                employeeScopeRepository,
                userRepository,
                roleRepository,
                walletRepository,
                userServiceRepository,
                new BCryptPasswordEncoder(),
                payoutBeneficiaryRepository,
                fundRequestRepository
        );

        stateHead = new Employee();
        stateHead.setId(UUID.randomUUID());
        stateHead.setEmployeeCode("EMP-SH-01");
        stateHead.setUsername("sh.bihar");
        stateHead.setFullName("Bihar State Head");
        stateHead.setEmployeeRole(EmployeeRole.STATE_HEADER);
        stateHead.setStatus(EmployeeStatus.ACTIVE);

        empPrincipal = new JwtPrincipal(stateHead.getId().toString(), stateHead.getUsername(), List.of("EMPLOYEE", "STATE_HEADER"));

        biharScope = new EmployeeScope();
        biharScope.setEmployee(stateHead);
        biharScope.setScopeType(EmployeeScopeType.STATE);
        biharScope.setStateName("Bihar");

        retailerRole = new Role(); retailerRole.setName(RoleName.RETAILER);
        distributorRole = new Role(); distributorRole.setName(RoleName.DISTRIBUTOR);

        when(employeeAuthService.requireActiveAuthenticatedEmployee(empPrincipal)).thenReturn(stateHead);
        when(employeeAuthService.toProfileView(stateHead)).thenReturn(
                new EmployeeDtos.EmployeeProfileView(
                        stateHead.getId().toString(), stateHead.getEmployeeCode(), stateHead.getUsername(),
                        stateHead.getFullName(), "9999999999", "sh@rupiksha.in", null,
                        "STATE_HEADER", "State Head", "ACTIVE", null, "Admin", "ADMIN",
                        "Bihar", List.of(), List.of(), null, null, null
                )
        );
        when(employeeRepository.findAll()).thenReturn(List.of(stateHead));
        when(employeeScopeRepository.findByEmployeeId(stateHead.getId())).thenReturn(List.of(biharScope));
    }

    private void grantPermissions(String... codes) {
        List<EmployeePermission> eps = Arrays.stream(codes).map(code -> {
            EmployeePermission ep = new EmployeePermission();
            ep.setEmployee(stateHead);
            ep.setPermissionCode(code);
            ep.setCategory("TEST");
            return ep;
        }).toList();
        when(permissionRepository.findByEmployeeId(stateHead.getId())).thenReturn(eps);
    }

    @Test
    void defaultDenyBlocksUnassignedPermissionsAndDynamicUpdateUnlocksImmediately() {
        grantPermissions(); // No permissions initially
        assertThrows(AccessDeniedException.class, () -> portalService.getDashboard(empPrincipal, null, null));
        assertThrows(AccessDeniedException.class, () -> portalService.listScopedMembers(empPrincipal, "RETAILER", null, null));
        assertThrows(AccessDeniedException.class, () -> portalService.listSubordinateHierarchyEmployees(empPrincipal, null, null));

        // Grant VIEW_DASHBOARD dynamically without recreating employee -> immediately permitted!
        grantPermissions(EmployeePermissionCatalog.VIEW_DASHBOARD);
        EmployeeDtos.EmployeeDashboardResponse dash = portalService.getDashboard(empPrincipal, null, null);
        assertTrue(dash.hasDashboardAccess());
    }

    @Test
    void crossStateIdorAndRoleMismatchAreBlocked() {
        grantPermissions(EmployeePermissionCatalog.VIEW_RETAILERS, EmployeePermissionCatalog.VIEW_USER_DETAILS);

        User biharRet = new User();
        biharRet.setId(UUID.randomUUID());
        biharRet.setUsername("ret.patna");
        biharRet.setFullName("Patna Retailer");
        biharRet.setStateName("Bihar");
        biharRet.setOnboardedByEmployeeId(stateHead.getId());
        biharRet.setRoles(Set.of(retailerRole));

        User unownedBiharRet = new User();
        unownedBiharRet.setId(UUID.randomUUID());
        unownedBiharRet.setUsername("ret.legacy.patna");
        unownedBiharRet.setFullName("Legacy Patna Retailer");
        unownedBiharRet.setStateName("Bihar");
        unownedBiharRet.setRoles(Set.of(retailerRole));

        User mhRet = new User();
        mhRet.setId(UUID.randomUUID());
        mhRet.setUsername("ret.pune");
        mhRet.setFullName("Pune Retailer");
        mhRet.setStateName("Maharashtra");
        mhRet.setOnboardedByEmployeeId(stateHead.getId());
        mhRet.setRoles(Set.of(retailerRole));

        User biharDist = new User();
        biharDist.setId(UUID.randomUUID());
        biharDist.setUsername("dist.patna");
        biharDist.setFullName("Patna Dist");
        biharDist.setStateName("Bihar");
        biharDist.setOnboardedByEmployeeId(stateHead.getId());
        biharDist.setRoles(Set.of(distributorRole));

        when(userRepository.findByOnboardedByEmployeeIdInWithParentAndRoles(any())).thenReturn(List.of(biharRet, mhRet, biharDist));
        when(userRepository.findById(mhRet.getId())).thenReturn(Optional.of(mhRet));
        when(userRepository.findById(unownedBiharRet.getId())).thenReturn(Optional.of(unownedBiharRet));
        when(userRepository.findById(biharRet.getId())).thenReturn(Optional.of(biharRet));
        when(walletRepository.findByUserId(biharRet.getId())).thenReturn(Optional.empty());
        when(walletRepository.findByUserIdIn(any())).thenReturn(List.of());

        List<EmployeeDtos.ScopedMemberSummary> members = portalService.listScopedMembers(empPrincipal, "ALL", null, null);
        assertEquals(1, members.size());
        assertEquals("ret.patna", members.get(0).username());

        // Requesting DISTRIBUTOR without VIEW_DISTRIBUTORS -> 403
        assertThrows(AccessDeniedException.class, () -> portalService.listScopedMembers(empPrincipal, "DISTRIBUTOR", null, null));

        // Direct ID lookup on Maharashtra retailer or unowned Bihar legacy retailer -> IDOR blocked (403)
        assertThrows(AccessDeniedException.class, () -> portalService.getScopedMemberDetail(empPrincipal, mhRet.getId()));
        assertThrows(AccessDeniedException.class, () -> portalService.getScopedMemberDetail(empPrincipal, unownedBiharRet.getId()));

        // Direct ID lookup on Bihar retailer -> allowed, and KYC status masked since VIEW_USER_KYC_STATUS not granted
        EmployeeDtos.ScopedMemberDetail detail = portalService.getScopedMemberDetail(empPrincipal, biharRet.getId());
        assertEquals("RESTRICTED", detail.summary().kycStatus());
    }

    @Test
    void controlledOnboardingEnforcesRolePermissionAndGeographicalScope() {
        grantPermissions(EmployeePermissionCatalog.CREATE_RETAILER_ACCOUNT);
        when(roleRepository.findByName(RoleName.RETAILER)).thenReturn(Optional.of(retailerRole));
        when(roleRepository.findByName(RoleName.DISTRIBUTOR)).thenReturn(Optional.of(distributorRole));
        when(userRepository.save(any(User.class))).thenAnswer(inv -> {
            User u = inv.getArgument(0);
            if (u.getId() == null) u.setId(UUID.randomUUID());
            return u;
        });

        // 1. Out-of-scope state (Gujarat) -> rejected
        EmployeeDtos.OnboardMemberRequest badStateReq = new EmployeeDtos.OnboardMemberRequest(
                "ret_gj_1", "9111222333", "retgj@test.com", "Gujarat Ret", "Pass@123", null,
                "RETAILER", "Gujarat", "Surat", "Surat", null, "395001", "Shop 1", "Shop A", null,
                null, null, null, null, null, null, null, null, null, null, null, null, null,
                null, null, null, null, null, null, null, null, null, null, null, null, null,
                null, null, null, null, null, null
        );
        assertThrows(AccessDeniedException.class, () -> portalService.onboardMember(empPrincipal, badStateReq, "1.1.1.1", "JUnit"));

        // 2. Unpermitted role (DISTRIBUTOR without CREATE_DISTRIBUTOR_ACCOUNT) -> rejected
        EmployeeDtos.OnboardMemberRequest badRoleReq = new EmployeeDtos.OnboardMemberRequest(
                "dist_br_1", "9111222334", "distbr@test.com", "Bihar Dist", "Pass@123", null,
                "DISTRIBUTOR", "Bihar", "Patna", "Patna", null, "800001", "Shop 2", "Shop B", null,
                null, null, null, null, null, null, null, null, null, null, null, null, null,
                null, null, null, null, null, null, null, null, null, null, null, null, null,
                null, null, null, null, null, null
        );
        assertThrows(AccessDeniedException.class, () -> portalService.onboardMember(empPrincipal, badRoleReq, "1.1.1.1", "JUnit"));

        // 3. Privileged ADMIN creation attempt -> rejected
        EmployeeDtos.OnboardMemberRequest adminReq = new EmployeeDtos.OnboardMemberRequest(
                "adm_fake", "9111222335", "admfake@test.com", "Fake Admin", "Pass@123", null,
                "ADMIN", "Bihar", "Patna", "Patna", null, "800001", "Shop 3", "Shop C", null,
                null, null, null, null, null, null, null, null, null, null, null, null, null,
                null, null, null, null, null, null, null, null, null, null, null, null, null,
                null, null, null, null, null, null
        );
        assertThrows(AccessDeniedException.class, () -> portalService.onboardMember(empPrincipal, adminReq, "1.1.1.1", "JUnit"));

        // 4. Valid in-scope Bihar Retailer creation -> succeeds with employee binding & wallet/services setup
        EmployeeDtos.OnboardMemberRequest okReq = new EmployeeDtos.OnboardMemberRequest(
                "ret_br_1", "9111222339", "retbr@test.com", "Bihar Retailer", "Pass@123", "1234",
                "RETAILER", "Bihar", "Patna", "Patna", null, "800001", "Kankarbagh", "Patna Digital", null,
                null, null, null, null, null, null, null, null, null, null, null, null, null,
                null, null, null, null, null, null, null, null, null, null, null, null, null,
                null, null, null, null, null, null
        );
        EmployeeDtos.ScopedMemberSummary created = portalService.onboardMember(empPrincipal, okReq, "1.1.1.1", "JUnit");
        assertEquals("Bihar", created.stateName());
        assertEquals(stateHead.getId().toString(), created.onboardedByEmployeeId());
        assertEquals("EMP-SH-01", created.onboardedByEmployeeCode());
        assertTrue(created.partyCode().startsWith("RPRBR"));
        verify(walletRepository).save(any(Wallet.class));
        verify(userServiceRepository, atLeastOnce()).save(any(UserService.class));
    }

    @Test
    void dashboardEnforcesPermissionIsolationForKycBeneficiariesWalletAndServiceCards() {
        User retApproved = new User();
        retApproved.setId(UUID.randomUUID());
        retApproved.setUsername("ret.patna.1");
        retApproved.setFullName("Approved Bihar Retailer");
        retApproved.setPartyCode("RPRBR10001");
        retApproved.setStateName("Bihar");
        retApproved.setStatus(UserStatus.APPROVED);
        retApproved.setKycStatus(KycStatus.APPROVED);
        retApproved.setOnboardedByEmployeeId(stateHead.getId());
        retApproved.setRoles(Set.of(retailerRole));

        User retPending = new User();
        retPending.setId(UUID.randomUUID());
        retPending.setUsername("ret.gaya.2");
        retPending.setFullName("Pending Bihar Retailer");
        retPending.setPartyCode("RPRBR10002");
        retPending.setStateName("Bihar");
        retPending.setStatus(UserStatus.PENDING);
        retPending.setKycStatus(KycStatus.PENDING);
        retPending.setOnboardedByEmployeeId(stateHead.getId());
        retPending.setRoles(Set.of(retailerRole));

        when(userRepository.findByOnboardedByEmployeeIdInWithParentAndRoles(any())).thenReturn(List.of(retApproved, retPending));
        when(walletRepository.sumBalancesForUsers(any())).thenReturn(List.<Object[]>of(new Object[]{new BigDecimal("1500.50"), new BigDecimal("200.00")}));
        when(fundRequestRepository.countPendingForUsers(any())).thenReturn(3L);
        when(payoutBeneficiaryRepository.countStatusByUserIds(any())).thenReturn(List.of(
                new Object[]{"APPROVED", 2L},
                new Object[]{"PENDING", 1L},
                new Object[]{"REJECTED", 1L}
        ));

        PayoutBeneficiary scopedBene = PayoutBeneficiary.builder()
                .id(11L).userId(retApproved.getId().toString())
                .beneficiaryName("Approved Bihar Vendor")
                .accountNumber("987654321012")
                .ifsc("SBIN0001234").bankName("SBI")
                .status("APPROVED").isVerified(true)
                .createdAt(LocalDateTime.now()).build();
        when(payoutBeneficiaryRepository.findByUserIdInOrderByCreatedAtDesc(any())).thenReturn(List.of(scopedBene));

        // 1. Without KYC / Details / Transaction permissions: KYC hidden, Bene Details blocked, Txn cards locked
        grantPermissions(EmployeePermissionCatalog.VIEW_DASHBOARD, EmployeePermissionCatalog.VIEW_RETAILERS);
        EmployeeDtos.EmployeeDashboardResponse restrictedDash = portalService.getDashboard(empPrincipal, null, null);
        assertFalse(restrictedDash.kycStats().hasAccess());
        assertEquals(0, restrictedDash.kycStats().done());
        assertTrue(restrictedDash.beneficiaryStats().hasAccess());
        assertFalse(restrictedDash.beneficiaryStats().canViewDetails());
        assertEquals(2, restrictedDash.beneficiaryStats().approved());
        assertThrows(AccessDeniedException.class, () -> portalService.getScopedDashboardBeneficiaries(empPrincipal, "ALL"));
        assertTrue(restrictedDash.serviceCards().stream().noneMatch(EmployeeDtos.ServiceCardStats::allowed));

        // 2. Grant KYC, User Details, and AEPS-only transaction permission
        grantPermissions(
                EmployeePermissionCatalog.VIEW_DASHBOARD,
                EmployeePermissionCatalog.VIEW_RETAILERS,
                EmployeePermissionCatalog.VIEW_USER_KYC_STATUS,
                EmployeePermissionCatalog.VIEW_USER_DETAILS,
                EmployeePermissionCatalog.VIEW_AEPS_TRANSACTIONS,
                EmployeePermissionCatalog.VIEW_TRANSACTION_METRICS
        );
        EmployeeDtos.EmployeeDashboardResponse fullDash = portalService.getDashboard(empPrincipal, null, null);
        assertTrue(fullDash.networkStats().hasAccess());
        assertEquals(2, fullDash.networkStats().totalRegistered());
        assertEquals(1, fullDash.networkStats().activeApproved());
        assertEquals(1, fullDash.networkStats().inactivePending());

        assertTrue(fullDash.kycStats().hasAccess());
        assertEquals(1, fullDash.kycStats().done());
        assertEquals(1, fullDash.kycStats().pending());

        assertTrue(fullDash.walletOverview().hasAccess());
        assertEquals(0, new BigDecimal("1500.50").compareTo(fullDash.walletOverview().totalNetworkFloat()));
        assertEquals(3L, fullDash.walletOverview().fundRequests());
        assertEquals(0, new BigDecimal("200.00").compareTo(fullDash.walletOverview().lockedAmount()));

        assertTrue(fullDash.beneficiaryStats().canViewDetails());
        assertTrue(fullDash.serviceCards().stream().filter(c -> "AEPS".equals(c.serviceKey())).findFirst().orElseThrow().allowed());
        assertFalse(fullDash.serviceCards().stream().filter(c -> "PAYOUT".equals(c.serviceKey())).findFirst().orElseThrow().allowed());

        List<EmployeeDtos.ScopedBeneficiaryItem> benes = portalService.getScopedDashboardBeneficiaries(empPrincipal, "ALL");
        assertEquals(1, benes.size());
        assertEquals("XXXXXXXX1012", benes.get(0).accountNumberMasked());
    }

    @Test
    void mappedSuperDistributorExposesConnectedDownlinesWithinScopeAndPermissions() {
        Role sdRole = new Role();
        sdRole.setName(RoleName.SUPER_DISTRIBUTOR);

        Employee otherStateHead = new Employee();
        otherStateHead.setId(UUID.randomUUID());
        otherStateHead.setEmployeeCode("EMP-SH-UP01");
        otherStateHead.setUsername("sh.up");
        otherStateHead.setFullName("UP State Head");
        otherStateHead.setEmployeeRole(EmployeeRole.STATE_HEADER);
        otherStateHead.setStatus(EmployeeStatus.ACTIVE);

        User sdBihar = new User();
        sdBihar.setId(UUID.randomUUID());
        sdBihar.setUsername("sd.bihar.01");
        sdBihar.setFullName("Bihar Super Distributor");
        sdBihar.setPartyCode("RPSDBR1001");
        sdBihar.setStateName("Bihar");
        sdBihar.setCity("Patna");
        sdBihar.setOnboardedByEmployeeId(stateHead.getId());
        sdBihar.setOnboardedByEmployeeCode(stateHead.getEmployeeCode());
        sdBihar.setRoles(Set.of(sdRole));

        User distBihar = new User();
        distBihar.setId(UUID.randomUUID());
        distBihar.setUsername("dist.bihar.01");
        distBihar.setFullName("Bihar Distributor");
        distBihar.setPartyCode("RPDBR2001");
        distBihar.setStateName("Bihar");
        distBihar.setCity("Gaya");
        distBihar.setParentUser(sdBihar);
        distBihar.setOnboardedByEmployeeId(stateHead.getId());
        distBihar.setRoles(Set.of(distributorRole));

        // Intentionally leave onboardedByEmployeeId null to verify parent-chain fallback in EmployeeScopeService
        User retBiharDownline = new User();
        retBiharDownline.setId(UUID.randomUUID());
        retBiharDownline.setUsername("ret.bihar.downline");
        retBiharDownline.setFullName("Connected Bihar Retailer");
        retBiharDownline.setPartyCode("RPRBR3001");
        retBiharDownline.setStateName("Bihar");
        retBiharDownline.setCity("Muzaffarpur");
        retBiharDownline.setParentUser(distBihar);
        retBiharDownline.setRoles(Set.of(retailerRole));

        // Out-of-territory child under same distributor must be blocked for Bihar State Head
        User retOutOfState = new User();
        retOutOfState.setId(UUID.randomUUID());
        retOutOfState.setUsername("ret.mh.downline");
        retOutOfState.setFullName("Maharashtra Retailer");
        retOutOfState.setStateName("Maharashtra");
        retOutOfState.setParentUser(distBihar);
        retOutOfState.setRoles(Set.of(retailerRole));

        when(employeeRepository.findAll()).thenReturn(List.of(stateHead, otherStateHead));
        when(userRepository.findByOnboardedByEmployeeIdInWithParentAndRoles(any())).thenReturn(List.of(sdBihar));
        when(userRepository.findByParentUserIdInWithParentAndRoles(List.of(sdBihar.getId())))
                .thenReturn(List.of(distBihar));
        when(userRepository.findByParentUserIdInWithParentAndRoles(List.of(distBihar.getId())))
                .thenReturn(List.of(retBiharDownline, retOutOfState));
        when(walletRepository.findByUserIdIn(any())).thenReturn(List.of());
        when(metricsService.computeMetrics(any(), any(), any(), any(), any(), any(), any()))
                .thenReturn(new EmployeeMetricsService.MetricsResult(
                        3, 3, 0, 0, new BigDecimal("7500.00"), List.of(), List.of(), List.of()
                ));

        grantPermissions(
                EmployeePermissionCatalog.VIEW_SUPER_DISTRIBUTORS,
                EmployeePermissionCatalog.VIEW_DISTRIBUTORS,
                EmployeePermissionCatalog.VIEW_RETAILERS,
                EmployeePermissionCatalog.VIEW_USER_DETAILS,
                EmployeePermissionCatalog.VIEW_AEPS_TRANSACTIONS
        );

        List<EmployeeDtos.ScopedMemberSummary> members = portalService.listScopedMembers(empPrincipal, "ALL", null, null);
        Set<String> usernames = members.stream().map(EmployeeDtos.ScopedMemberSummary::username).collect(java.util.stream.Collectors.toSet());
        assertEquals(Set.of("sd.bihar.01", "dist.bihar.01", "ret.bihar.downline"), usernames);

        // Verify scoped transactions only include the 3 valid hierarchy + territory users
        portalService.listScopedTransactions(empPrincipal, "AEPS", null, null, null, null, 0, 20);
        @SuppressWarnings("unchecked")
        ArgumentCaptor<Map<UUID, User>> usersCaptor = ArgumentCaptor.forClass(Map.class);
        verify(metricsService).computeMetrics(usersCaptor.capture(), any(), any(), any(), eq("AEPS"), any(), any());
        assertEquals(Set.of(sdBihar.getId(), distBihar.getId(), retBiharDownline.getId()), usersCaptor.getValue().keySet());

        // Removing VIEW_RETAILERS permission must hide connected Retailers even though they are in hierarchy/scope
        grantPermissions(EmployeePermissionCatalog.VIEW_SUPER_DISTRIBUTORS, EmployeePermissionCatalog.VIEW_DISTRIBUTORS);
        List<EmployeeDtos.ScopedMemberSummary> filtered = portalService.listScopedMembers(empPrincipal, "ALL", null, null);
        assertEquals(Set.of("sd.bihar.01", "dist.bihar.01"),
                filtered.stream().map(EmployeeDtos.ScopedMemberSummary::username).collect(java.util.stream.Collectors.toSet()));
    }

    @Test
    void managerHierarchyAndSiblingIsolationWorkAcrossZonalAndStateHeads() {
        Employee patnaZonalHead = new Employee();
        patnaZonalHead.setId(UUID.randomUUID());
        patnaZonalHead.setEmployeeCode("EMP-ZH-PAT01");
        patnaZonalHead.setUsername("zh.patna");
        patnaZonalHead.setFullName("Patna Zonal Head");
        patnaZonalHead.setEmployeeRole(EmployeeRole.REGIONAL_HEADER);
        patnaZonalHead.setStatus(EmployeeStatus.ACTIVE);
        patnaZonalHead.setReportingManagerId(stateHead.getId());

        Employee gayaZonalHead = new Employee();
        gayaZonalHead.setId(UUID.randomUUID());
        gayaZonalHead.setEmployeeCode("EMP-ZH-GAY01");
        gayaZonalHead.setUsername("zh.gaya");
        gayaZonalHead.setFullName("Gaya Zonal Head");
        gayaZonalHead.setEmployeeRole(EmployeeRole.REGIONAL_HEADER);
        gayaZonalHead.setStatus(EmployeeStatus.ACTIVE);
        gayaZonalHead.setReportingManagerId(stateHead.getId());

        EmployeeScope patnaScope = new EmployeeScope();
        patnaScope.setEmployee(patnaZonalHead);
        patnaScope.setScopeType(EmployeeScopeType.ZONE);
        patnaScope.setStateName("Bihar");
        patnaScope.setCityOrDistrict("Patna");

        EmployeeScope gayaScope = new EmployeeScope();
        gayaScope.setEmployee(gayaZonalHead);
        gayaScope.setScopeType(EmployeeScopeType.ZONE);
        gayaScope.setStateName("Bihar");
        gayaScope.setCityOrDistrict("Gaya");

        JwtPrincipal patnaPrincipal = new JwtPrincipal(patnaZonalHead.getId().toString(), "zh.patna", List.of("EMPLOYEE", "REGIONAL_HEADER"));
        JwtPrincipal gayaPrincipal = new JwtPrincipal(gayaZonalHead.getId().toString(), "zh.gaya", List.of("EMPLOYEE", "REGIONAL_HEADER"));

        User patnaRetailer = new User();
        patnaRetailer.setId(UUID.randomUUID());
        patnaRetailer.setUsername("ret.patna.mapped");
        patnaRetailer.setFullName("Mapped Patna Retailer");
        patnaRetailer.setStateName("Bihar");
        patnaRetailer.setCity("Patna");
        patnaRetailer.setOnboardedByEmployeeId(patnaZonalHead.getId());
        patnaRetailer.setRoles(Set.of(retailerRole));

        when(employeeRepository.findAll()).thenReturn(List.of(stateHead, patnaZonalHead, gayaZonalHead));
        when(employeeAuthService.requireActiveAuthenticatedEmployee(patnaPrincipal)).thenReturn(patnaZonalHead);
        when(employeeAuthService.requireActiveAuthenticatedEmployee(gayaPrincipal)).thenReturn(gayaZonalHead);
        when(employeeScopeRepository.findByEmployeeId(patnaZonalHead.getId())).thenReturn(List.of(patnaScope));
        when(employeeScopeRepository.findByEmployeeId(gayaZonalHead.getId())).thenReturn(List.of(gayaScope));

        EmployeePermission allowRet = new EmployeePermission();
        allowRet.setPermissionCode(EmployeePermissionCatalog.VIEW_RETAILERS);
        EmployeePermission allowDetails = new EmployeePermission();
        allowDetails.setPermissionCode(EmployeePermissionCatalog.VIEW_USER_DETAILS);
        when(permissionRepository.findByEmployeeId(patnaZonalHead.getId())).thenReturn(List.of(allowRet, allowDetails));
        when(permissionRepository.findByEmployeeId(gayaZonalHead.getId())).thenReturn(List.of(allowRet, allowDetails));
        grantPermissions(EmployeePermissionCatalog.VIEW_RETAILERS, EmployeePermissionCatalog.VIEW_USER_DETAILS);

        when(userRepository.findById(patnaRetailer.getId())).thenReturn(Optional.of(patnaRetailer));
        when(walletRepository.findByUserId(patnaRetailer.getId())).thenReturn(Optional.empty());
        when(walletRepository.findByUserIdIn(any())).thenReturn(List.of());
        when(userRepository.findByOnboardedByEmployeeIdInWithParentAndRoles(any())).thenAnswer(inv -> {
            @SuppressWarnings("unchecked")
            Set<UUID> ids = inv.getArgument(0);
            return ids.contains(patnaZonalHead.getId()) ? List.of(patnaRetailer) : List.of();
        });

        // 1. Assigned Patna Zonal Head sees Patna Retailer
        assertEquals(1, portalService.listScopedMembers(patnaPrincipal, "RETAILER", null, null).size());
        // 2. Parent Bihar State Head inherits subordinate Zonal Head visibility
        assertEquals(1, portalService.listScopedMembers(empPrincipal, "RETAILER", null, null).size());
        // 3. Sibling Gaya Zonal Head cannot see or fetch Patna Retailer by ID
        assertTrue(portalService.listScopedMembers(gayaPrincipal, "RETAILER", null, null).isEmpty());
        assertThrows(AccessDeniedException.class, () -> portalService.getScopedMemberDetail(gayaPrincipal, patnaRetailer.getId()));
    }

    @Test
    void reassignmentAwayFromEmployeeImmediatelyRevokesAccessToUserAndDownlines() {
        User dist = new User();
        dist.setId(UUID.randomUUID());
        dist.setUsername("dist.reassigned");
        dist.setFullName("Reassigned Distributor");
        dist.setStateName("Bihar");
        dist.setOnboardedByEmployeeId(stateHead.getId());
        dist.setRoles(Set.of(distributorRole));

        User connectedRet = new User();
        connectedRet.setId(UUID.randomUUID());
        connectedRet.setUsername("ret.connected");
        connectedRet.setFullName("Connected Retailer");
        connectedRet.setStateName("Bihar");
        connectedRet.setParentUser(dist);
        connectedRet.setOnboardedByEmployeeId(stateHead.getId());
        connectedRet.setRoles(Set.of(retailerRole));

        grantPermissions(EmployeePermissionCatalog.VIEW_DISTRIBUTORS, EmployeePermissionCatalog.VIEW_RETAILERS, EmployeePermissionCatalog.VIEW_USER_DETAILS);
        when(userRepository.findById(dist.getId())).thenReturn(Optional.of(dist));
        when(userRepository.findById(connectedRet.getId())).thenReturn(Optional.of(connectedRet));
        when(walletRepository.findByUserId(any())).thenReturn(Optional.empty());
        when(walletRepository.findByUserIdIn(any())).thenReturn(List.of());
        when(userRepository.findByOnboardedByEmployeeIdInWithParentAndRoles(any())).thenAnswer(inv -> {
            @SuppressWarnings("unchecked")
            Set<UUID> ids = inv.getArgument(0);
            List<User> list = new ArrayList<>();
            if (dist.getOnboardedByEmployeeId() != null && ids.contains(dist.getOnboardedByEmployeeId())) list.add(dist);
            if (connectedRet.getOnboardedByEmployeeId() != null && ids.contains(connectedRet.getOnboardedByEmployeeId())) list.add(connectedRet);
            return list;
        });

        assertEquals(2, portalService.listScopedMembers(empPrincipal, "ALL", null, null).size());
        assertNotNull(portalService.getScopedMemberDetail(empPrincipal, connectedRet.getId()));

        // Simulate Admin remapping Distributor (+ propagating to downline) away from stateHead to Admin
        dist.setOnboardedByEmployeeId(null);
        dist.setOnboardedByEmployeeCode(null);
        connectedRet.setOnboardedByEmployeeId(null);
        connectedRet.setOnboardedByEmployeeCode(null);

        assertTrue(portalService.listScopedMembers(empPrincipal, "ALL", null, null).isEmpty());
        assertThrows(AccessDeniedException.class, () -> portalService.getScopedMemberDetail(empPrincipal, dist.getId()));
        assertThrows(AccessDeniedException.class, () -> portalService.getScopedMemberDetail(empPrincipal, connectedRet.getId()));
    }
}
