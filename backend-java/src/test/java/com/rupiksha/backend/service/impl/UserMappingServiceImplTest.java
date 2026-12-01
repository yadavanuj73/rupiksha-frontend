package com.rupiksha.backend.service.impl;

import com.rupiksha.backend.api.dto.UserMappingDtos.*;
import com.rupiksha.backend.domain.*;
import com.rupiksha.backend.repository.EmployeeRepository;
import com.rupiksha.backend.repository.EmployeeScopeRepository;
import com.rupiksha.backend.repository.UserMappingRepository;
import com.rupiksha.backend.repository.UserRepository;
import com.rupiksha.backend.security.JwtPrincipal;
import com.rupiksha.backend.service.EmployeeAuditService;
import com.rupiksha.backend.service.EmployeeScopeService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.*;
import org.springframework.security.access.AccessDeniedException;

import java.time.Instant;
import java.util.*;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class UserMappingServiceImplTest {

    @Mock
    private UserRepository userRepository;

    @Mock
    private UserMappingRepository userMappingRepository;

    @Mock
    private EmployeeRepository employeeRepository;

    @Mock
    private EmployeeScopeRepository employeeScopeRepository;

    @Mock
    private EmployeeScopeService employeeScopeService;

    @Mock
    private EmployeeAuditService employeeAuditService;

    private UserMappingServiceImpl userMappingService;

    private User adminUser;
    private User retailerUser;
    private User distributorUser;
    private User superDistributorUser;
    private Employee nationalHead;
    private Employee stateHeadBihar;
    private Employee stateHeadMaharashtra;
    private Employee zonalHeadPatna;
    private JwtPrincipal adminPrincipal;

    @BeforeEach
    void setUp() {
        userMappingService = new UserMappingServiceImpl(
                userRepository,
                userMappingRepository,
                employeeRepository,
                employeeScopeRepository,
                employeeScopeService,
                employeeAuditService
        );

        Role adminRole = new Role();
        adminRole.setName(RoleName.ADMIN);

        Role retailerRole = new Role();
        retailerRole.setName(RoleName.RETAILER);

        Role distRole = new Role();
        distRole.setName(RoleName.DISTRIBUTOR);

        Role sdRole = new Role();
        sdRole.setName(RoleName.SUPER_DISTRIBUTOR);

        adminUser = new User();
        adminUser.setId(UUID.randomUUID());
        adminUser.setUsername("admin");
        adminUser.setFullName("System Admin");
        adminUser.setMobile("9999999999");
        adminUser.setPartyCode("RPADM00001");
        adminUser.setStatus(UserStatus.ACTIVE);
        adminUser.setRoles(Set.of(adminRole));

        retailerUser = new User();
        retailerUser.setId(UUID.randomUUID());
        retailerUser.setUsername("9876543210");
        retailerUser.setFullName("Ramesh Retailer");
        retailerUser.setMobile("9876543210");
        retailerUser.setPartyCode("RPRBR10001");
        retailerUser.setShopAddress("Boring Road, Patna");
        retailerUser.setCity("Patna");
        retailerUser.setStateName("Bihar");
        retailerUser.setStatus(UserStatus.ACTIVE);
        retailerUser.setRoles(Set.of(retailerRole));

        distributorUser = new User();
        distributorUser.setId(UUID.randomUUID());
        distributorUser.setUsername("8888888888");
        distributorUser.setFullName("Dinesh Distributor");
        distributorUser.setMobile("8888888888");
        distributorUser.setPartyCode("RPDBR20002");
        distributorUser.setShopAddress("Kankarbagh, Patna");
        distributorUser.setCity("Patna");
        distributorUser.setStateName("Bihar");
        distributorUser.setStatus(UserStatus.ACTIVE);
        distributorUser.setRoles(Set.of(distRole));

        superDistributorUser = new User();
        superDistributorUser.setId(UUID.randomUUID());
        superDistributorUser.setUsername("7777777777");
        superDistributorUser.setFullName("Suresh SuperDistributor");
        superDistributorUser.setMobile("7777777777");
        superDistributorUser.setPartyCode("RPSDBR30003");
        superDistributorUser.setCity("Patna");
        superDistributorUser.setStateName("Bihar");
        superDistributorUser.setStatus(UserStatus.ACTIVE);
        superDistributorUser.setRoles(Set.of(sdRole));

        nationalHead = buildEmployee(
                "EMP-NH-001", "nh_india", "Nikhil National Head",
                "9111111111", "nh@rupiksha.in", EmployeeRole.NATIONAL_HEADER, null, "All India"
        );
        stateHeadBihar = buildEmployee(
                "EMP-SH-BR01", "sh_bihar", "Bijay State Head",
                "9222222222", "sh.br@rupiksha.in", EmployeeRole.STATE_HEADER, nationalHead.getId(), "Bihar"
        );
        stateHeadMaharashtra = buildEmployee(
                "EMP-SH-MH01", "sh_mh", "Manoj State Head MH",
                "9333333333", "sh.mh@rupiksha.in", EmployeeRole.STATE_HEADER, nationalHead.getId(), "Maharashtra"
        );
        zonalHeadPatna = buildEmployee(
                "EMP-ZH-PAT01", "zh_patna", "Zafar Zonal Head",
                "9444444444", "zh.patna@rupiksha.in", EmployeeRole.REGIONAL_HEADER, stateHeadBihar.getId(), "Patna Zone"
        );

        adminPrincipal = new JwtPrincipal(adminUser.getId().toString(), "admin", List.of("ROLE_ADMIN"));
    }

    private Employee buildEmployee(
            String code,
            String username,
            String fullName,
            String mobile,
            String email,
            EmployeeRole role,
            UUID reportingManagerId,
            String territoryLabel
    ) {
        Employee emp = new Employee();
        emp.setId(UUID.randomUUID());
        emp.setEmployeeCode(code);
        emp.setUsername(username);
        emp.setFullName(fullName);
        emp.setMobile(mobile);
        emp.setEmail(email);
        emp.setEmployeeRole(role);
        emp.setStatus(EmployeeStatus.ACTIVE);
        emp.setReportingManagerId(reportingManagerId);
        emp.setTerritoryLabel(territoryLabel);
        return emp;
    }

    private void stubMappingSave(UUID userId) {
        when(userRepository.findByUsername("admin")).thenReturn(Optional.of(adminUser));
        when(userMappingRepository.findAllByUserIdAndStatus(userId, "ACTIVE"))
                .thenReturn(Collections.emptyList());
        when(userMappingRepository.save(any(UserMapping.class))).thenAnswer(inv -> {
            UserMapping um = inv.getArgument(0);
            if (um.getId() == null) um.setId(UUID.randomUUID());
            um.setCreatedAt(Instant.now());
            return um;
        });
    }

    @Test
    @DisplayName("Search Retailers - Should sanitize query and return eligible retailers with non-sensitive fields")
    void testSearchRetailers() {
        Pageable pageable = PageRequest.of(0, 10);
        when(userRepository.findByRoleAndSearch(eq(RoleName.RETAILER), eq("9876543210"), eq(pageable)))
                .thenReturn(new PageImpl<>(List.of(retailerUser), pageable, 1));

        Page<UserMappingSearchDto> result = userMappingService.searchRetailers("+91 9876543210", pageable);

        assertThat(result.getContent()).hasSize(1);
        UserMappingSearchDto dto = result.getContent().get(0);
        assertThat(dto.getFullName()).isEqualTo("Ramesh Retailer");
        assertThat(dto.getMobile()).isEqualTo("9876543210");
        assertThat(dto.getPartyCode()).isEqualTo("RPRBR10001");
        assertThat(dto.getRole()).isEqualTo("RETAILER");
    }

    @Test
    @DisplayName("Search Distributors - Should return only active/approved distributors")
    void testSearchDistributors() {
        Pageable pageable = PageRequest.of(0, 10);
        when(userRepository.findEligibleParentsByRoleAndSearch(eq(RoleName.DISTRIBUTOR), eq("RPDBR"), eq(pageable)))
                .thenReturn(new PageImpl<>(List.of(distributorUser), pageable, 1));

        Page<UserMappingSearchDto> result = userMappingService.searchDistributors("RPDBR", pageable);

        assertThat(result.getContent()).hasSize(1);
        assertThat(result.getContent().get(0).getPartyCode()).isEqualTo("RPDBR20002");
        assertThat(result.getContent().get(0).getRole()).isEqualTo("DISTRIBUTOR");
    }

    @Test
    @DisplayName("Map User to Admin - Should update parentUser to Admin and record UserMapping audit")
    void testMapUserToAdmin_Success() {
        retailerUser.setParentUser(distributorUser);
        retailerUser.setAddedByRole("DISTRIBUTOR");
        retailerUser.setAddedByName("Dinesh Distributor");

        when(userRepository.findById(retailerUser.getId())).thenReturn(Optional.of(retailerUser));
        when(userRepository.findByUsername("admin")).thenReturn(Optional.of(adminUser));
        when(userMappingRepository.findAllByUserIdAndStatus(retailerUser.getId(), "ACTIVE"))
                .thenReturn(Collections.emptyList());
        when(userMappingRepository.save(any(UserMapping.class))).thenAnswer(inv -> {
            UserMapping um = inv.getArgument(0);
            um.setId(UUID.randomUUID());
            um.setCreatedAt(Instant.now());
            return um;
        });

        UserMappingRequest req = UserMappingRequest.builder()
                .retailerId(retailerUser.getId())
                .targetRole("ADMIN")
                .reason("Direct admin mapping requested")
                .build();

        UserMappingResponseDto response = userMappingService.mapUser(req, adminPrincipal);

        assertThat(response).isNotNull();
        assertThat(response.getParentRole()).isEqualTo("ADMIN");
        assertThat(retailerUser.getParentUser()).isEqualTo(adminUser);
        assertThat(retailerUser.getAddedByRole()).isEqualTo("ADMIN");

        verify(userRepository).save(retailerUser);
        verify(userMappingRepository).save(any(UserMapping.class));
    }

    @Test
    @DisplayName("Map User to Distributor - Should update hierarchy and record UserMapping audit with REMAPPING")
    void testMapUserToDistributor_Success() {
        when(userRepository.findById(retailerUser.getId())).thenReturn(Optional.of(retailerUser));
        when(userRepository.findById(distributorUser.getId())).thenReturn(Optional.of(distributorUser));
        when(userRepository.findByUsername("admin")).thenReturn(Optional.of(adminUser));

        UserMapping existingActive = UserMapping.builder()
                .id(UUID.randomUUID())
                .user(retailerUser)
                .status("ACTIVE")
                .build();
        when(userMappingRepository.findAllByUserIdAndStatus(retailerUser.getId(), "ACTIVE"))
                .thenReturn(List.of(existingActive));
        when(userMappingRepository.save(any(UserMapping.class))).thenAnswer(inv -> {
            UserMapping um = inv.getArgument(0);
            if (um.getId() == null) um.setId(UUID.randomUUID());
            um.setCreatedAt(Instant.now());
            return um;
        });

        UserMappingRequest req = UserMappingRequest.builder()
                .retailerId(retailerUser.getId())
                .targetRole("DISTRIBUTOR")
                .targetParentId(distributorUser.getId())
                .reason("Assigned to regional distributor")
                .build();

        UserMappingResponseDto response = userMappingService.mapUser(req, adminPrincipal);

        assertThat(response.getParentRole()).isEqualTo("DISTRIBUTOR");
        assertThat(response.getParentId()).isEqualTo(distributorUser.getId());
        assertThat(retailerUser.getParentUser()).isEqualTo(distributorUser);
        assertThat(retailerUser.getAddedByRole()).isEqualTo("DISTRIBUTOR");
        assertThat(existingActive.getStatus()).isEqualTo("SUPERSEDED");

        ArgumentCaptor<UserMapping> captor = ArgumentCaptor.forClass(UserMapping.class);
        verify(userMappingRepository, atLeastOnce()).save(captor.capture());
        UserMapping savedMapping = captor.getValue();
        assertThat(savedMapping.getStatus()).isEqualTo("ACTIVE");
        assertThat(savedMapping.getNewParentRole()).isEqualTo("DISTRIBUTOR");
        assertThat(savedMapping.getNewParent()).isEqualTo(distributorUser);
    }

    @Test
    @DisplayName("Map User to Super Distributor - Should update hierarchy directly under Super Distributor")
    void testMapUserToSuperDistributor_Success() {
        when(userRepository.findById(retailerUser.getId())).thenReturn(Optional.of(retailerUser));
        when(userRepository.findById(superDistributorUser.getId())).thenReturn(Optional.of(superDistributorUser));
        when(userRepository.findByUsername("admin")).thenReturn(Optional.of(adminUser));
        when(userMappingRepository.findAllByUserIdAndStatus(retailerUser.getId(), "ACTIVE"))
                .thenReturn(Collections.emptyList());
        when(userMappingRepository.save(any(UserMapping.class))).thenAnswer(inv -> {
            UserMapping um = inv.getArgument(0);
            um.setId(UUID.randomUUID());
            um.setCreatedAt(Instant.now());
            return um;
        });

        UserMappingRequest req = UserMappingRequest.builder()
                .retailerId(retailerUser.getId())
                .targetRole("SUPER_DISTRIBUTOR")
                .targetParentId(superDistributorUser.getId())
                .reason("Direct super distributor mapping")
                .build();

        UserMappingResponseDto response = userMappingService.mapUser(req, adminPrincipal);

        assertThat(response.getParentRole()).isEqualTo("SUPER_DISTRIBUTOR");
        assertThat(retailerUser.getParentUser()).isEqualTo(superDistributorUser);
        assertThat(retailerUser.getAddedByRole()).isEqualTo("SUPER_DISTRIBUTOR");
    }

    @Test
    @DisplayName("Map User to Themselves - Should throw IllegalArgumentException")
    void testMapUser_SelfMapping_Rejected() {
        when(userRepository.findById(retailerUser.getId())).thenReturn(Optional.of(retailerUser));

        UserMappingRequest req = UserMappingRequest.builder()
                .retailerId(retailerUser.getId())
                .targetRole("DISTRIBUTOR")
                .targetParentId(retailerUser.getId())
                .build();

        assertThatThrownBy(() -> userMappingService.mapUser(req, adminPrincipal))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Cannot map a user to themselves");
    }

    @Test
    @DisplayName("Map User Circular Hierarchy - Should throw IllegalStateException")
    void testMapUser_CircularHierarchy_Rejected() {
        distributorUser.setParentUser(retailerUser); // Circular dependency

        when(userRepository.findById(retailerUser.getId())).thenReturn(Optional.of(retailerUser));
        when(userRepository.findById(distributorUser.getId())).thenReturn(Optional.of(distributorUser));

        UserMappingRequest req = UserMappingRequest.builder()
                .retailerId(retailerUser.getId())
                .targetRole("DISTRIBUTOR")
                .targetParentId(distributorUser.getId())
                .build();

        assertThatThrownBy(() -> userMappingService.mapUser(req, adminPrincipal))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("Circular hierarchy relationship detected");
    }

    @Test
    @DisplayName("Map User to Inactive Parent - Should throw IllegalStateException")
    void testMapUser_InactiveParent_Rejected() {
        distributorUser.setStatus(UserStatus.REJECTED);

        when(userRepository.findById(retailerUser.getId())).thenReturn(Optional.of(retailerUser));
        when(userRepository.findById(distributorUser.getId())).thenReturn(Optional.of(distributorUser));

        UserMappingRequest req = UserMappingRequest.builder()
                .retailerId(retailerUser.getId())
                .targetRole("DISTRIBUTOR")
                .targetParentId(distributorUser.getId())
                .build();

        assertThatThrownBy(() -> userMappingService.mapUser(req, adminPrincipal))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("Cannot map under an inactive or rejected Distributor");
    }

    @Test
    @DisplayName("Map User with Duplicate Mapping - Should throw IllegalStateException")
    void testMapUser_DuplicateMapping_Rejected() {
        retailerUser.setParentUser(distributorUser);

        when(userRepository.findById(retailerUser.getId())).thenReturn(Optional.of(retailerUser));
        when(userRepository.findById(distributorUser.getId())).thenReturn(Optional.of(distributorUser));

        UserMappingRequest req = UserMappingRequest.builder()
                .retailerId(retailerUser.getId())
                .targetRole("DISTRIBUTOR")
                .targetParentId(distributorUser.getId())
                .build();

        assertThatThrownBy(() -> userMappingService.mapUser(req, adminPrincipal))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("already mapped under the selected user");
    }

    @Test
    @DisplayName("Get Current Mappings List - Should return paginated items with mapped parent")
    void testGetCurrentMappingsList() {
        retailerUser.setParentUser(distributorUser);
        Pageable pageable = PageRequest.of(0, 10);

        when(userRepository.findByRoleAndSearch(eq(RoleName.RETAILER), eq(""), eq(pageable)))
                .thenReturn(new PageImpl<>(List.of(retailerUser), pageable, 1));
        when(userMappingRepository.findTopByUserIdAndStatusOrderByCreatedAtDesc(retailerUser.getId(), "ACTIVE"))
                .thenReturn(Optional.empty());

        Page<UserMappingTableItemDto> result = userMappingService.getCurrentMappingsList("", "ALL", pageable);

        assertThat(result.getContent()).hasSize(1);
        UserMappingTableItemDto item = result.getContent().get(0);
        assertThat(item.getRetailerName()).isEqualTo("Ramesh Retailer");
        assertThat(item.getMappedUnder()).isEqualTo("DISTRIBUTOR");
        assertThat(item.getParentName()).isEqualTo("Dinesh Distributor");
    }

    @Test
    @DisplayName("Get Mapping History - Should return paginated audit logs")
    void testGetMappingHistory() {
        UserMapping historyItem = UserMapping.builder()
                .id(UUID.randomUUID())
                .user(retailerUser)
                .newParentRole("DISTRIBUTOR")
                .newParentName("Dinesh Distributor")
                .actionType("REMAPPING")
                .mappedByAdminUsername("admin")
                .status("ACTIVE")
                .createdAt(Instant.now())
                .build();

        Pageable pageable = PageRequest.of(0, 10);
        when(userMappingRepository.findHistoryWithFilters(eq(retailerUser.getId()), eq(""), eq(pageable)))
                .thenReturn(new PageImpl<>(List.of(historyItem), pageable, 1));

        Page<UserMappingHistoryDto> result = userMappingService.getMappingHistory("", retailerUser.getId(), pageable);

        assertThat(result.getContent()).hasSize(1);
        assertThat(result.getContent().get(0).getActionType()).isEqualTo("REMAPPING");
        assertThat(result.getContent()).hasSize(1);
        assertThat(result.getContent().get(0).getActionType()).isEqualTo("REMAPPING");
        assertThat(result.getContent().get(0).getNewParentRole()).isEqualTo("DISTRIBUTOR");
    }

    private EmployeeScope buildScope(Employee emp, EmployeeScopeType type, String state, String zone) {
        EmployeeScope scope = new EmployeeScope();
        scope.setId(UUID.randomUUID());
        scope.setEmployee(emp);
        scope.setScopeType(type);
        scope.setStateName(state);
        scope.setZoneName(zone);
        return scope;
    }

    @Test
    @DisplayName("Map Retailer to National Head Employee - Should succeed regardless of state and audit employee mapping")
    void testMapRetailerToEmployee_NationalHead_Success() {
        when(userRepository.findById(retailerUser.getId())).thenReturn(Optional.of(retailerUser));
        when(employeeRepository.findById(nationalHead.getId())).thenReturn(Optional.of(nationalHead));
        when(employeeScopeRepository.findByEmployeeId(nationalHead.getId())).thenReturn(Collections.emptyList());
        stubMappingSave(retailerUser.getId());

        UserMappingRequest req = UserMappingRequest.builder()
                .userId(retailerUser.getId())
                .sourceRole("RETAILER")
                .targetRole("EMPLOYEE")
                .targetParentId(nationalHead.getId())
                .reason("Direct national sales oversight")
                .build();

        UserMappingResponseDto res = userMappingService.mapUser(req, adminPrincipal);

        assertThat(res.getUserRole()).isEqualTo("RETAILER");
        assertThat(res.getParentRole()).isEqualTo("EMPLOYEE");
        assertThat(res.getParentSubRole()).isEqualTo("National Head");
        assertThat(res.getParentId()).isEqualTo(nationalHead.getId());
        assertThat(res.getParentPartyCode()).isEqualTo("EMP-NH-001");
        assertThat(retailerUser.getParentUser()).isNull();
        assertThat(retailerUser.getOnboardedByEmployeeId()).isEqualTo(nationalHead.getId());
        assertThat(retailerUser.getOnboardedByEmployeeCode()).isEqualTo("EMP-NH-001");
        assertThat(retailerUser.getAddedByRole()).isEqualTo("EMPLOYEE");

        ArgumentCaptor<UserMapping> cap = ArgumentCaptor.forClass(UserMapping.class);
        verify(userMappingRepository).save(cap.capture());
        assertThat(cap.getValue().getNewParent()).isNull();
        assertThat(cap.getValue().getNewParentEmployee()).isEqualTo(nationalHead);
        assertThat(cap.getValue().getNewParentSubRole()).isEqualTo("NATIONAL_HEADER");

        verify(employeeAuditService).log(
                eq(nationalHead), eq("ADMIN"), eq(adminUser.getId().toString()), eq("admin"),
                eq("USER_MAPPED_TO_EMPLOYEE"), eq(retailerUser.getId()), eq(nationalHead.getId()),
                anyString(), isNull(), isNull(), eq("SUCCESS")
        );
    }

    @Test
    @DisplayName("Map Retailer to State Head Employee within territory - Should validate scope and succeed")
    void testMapRetailerToEmployee_StateHeadWithinTerritory_Success() {
        EmployeeScope biharScope = buildScope(stateHeadBihar, EmployeeScopeType.STATE, "Bihar", null);

        when(userRepository.findById(retailerUser.getId())).thenReturn(Optional.of(retailerUser));
        when(employeeRepository.findById(stateHeadBihar.getId())).thenReturn(Optional.of(stateHeadBihar));
        when(employeeScopeRepository.findByEmployeeId(stateHeadBihar.getId())).thenReturn(List.of(biharScope));
        when(employeeScopeService.isUserInEmployeeScope(retailerUser, stateHeadBihar, List.of(biharScope)))
                .thenReturn(true);
        stubMappingSave(retailerUser.getId());

        UserMappingRequest req = UserMappingRequest.builder()
                .userId(retailerUser.getId())
                .sourceRole("RETAILER")
                .targetRole("EMPLOYEE")
                .targetParentId(stateHeadBihar.getId())
                .reason("Bihar territory alignment")
                .build();

        UserMappingResponseDto res = userMappingService.mapUser(req, adminPrincipal);

        assertThat(res.getParentRole()).isEqualTo("EMPLOYEE");
        assertThat(res.getParentSubRole()).isEqualTo("State Head");
        assertThat(retailerUser.getOnboardedByEmployeeId()).isEqualTo(stateHeadBihar.getId());
    }

    @Test
    @DisplayName("Map Distributor to Admin - Should assign Admin parent and clear employee linkage on Distributor & downlines")
    void testMapDistributorToAdmin_ClearsEmployeeAndPreservesDownline() {
        distributorUser.setOnboardedByEmployeeId(stateHeadBihar.getId());
        distributorUser.setOnboardedByEmployeeCode(stateHeadBihar.getEmployeeCode());
        retailerUser.setParentUser(distributorUser);
        retailerUser.setOnboardedByEmployeeId(stateHeadBihar.getId());
        retailerUser.setOnboardedByEmployeeCode(stateHeadBihar.getEmployeeCode());

        when(userRepository.findById(distributorUser.getId())).thenReturn(Optional.of(distributorUser));
        when(employeeRepository.findById(stateHeadBihar.getId())).thenReturn(Optional.of(stateHeadBihar));
        when(userRepository.findByParentUserIdInWithParentAndRoles(List.of(distributorUser.getId())))
                .thenReturn(List.of(retailerUser));
        when(userRepository.findByParentUserIdInWithParentAndRoles(List.of(retailerUser.getId())))
                .thenReturn(Collections.emptyList());
        stubMappingSave(distributorUser.getId());

        UserMappingRequest req = UserMappingRequest.builder()
                .userId(distributorUser.getId())
                .sourceRole("DISTRIBUTOR")
                .targetRole("ADMIN")
                .reason("Move back under direct Admin")
                .build();

        UserMappingResponseDto res = userMappingService.mapUser(req, adminPrincipal);

        assertThat(res.getUserRole()).isEqualTo("DISTRIBUTOR");
        assertThat(res.getParentRole()).isEqualTo("ADMIN");
        assertThat(res.getDownlinePreservedCount()).isEqualTo(1L);
        assertThat(distributorUser.getParentUser()).isEqualTo(adminUser);
        assertThat(distributorUser.getOnboardedByEmployeeId()).isNull();
        assertThat(retailerUser.getParentUser()).isEqualTo(distributorUser);
        assertThat(retailerUser.getOnboardedByEmployeeId()).isNull();

        verify(userRepository).saveAll(List.of(retailerUser));
        verify(employeeAuditService).log(
                eq(stateHeadBihar), eq("ADMIN"), eq(adminUser.getId().toString()), eq("admin"),
                eq("USER_UNMAPPED_FROM_EMPLOYEE"), eq(distributorUser.getId()), eq(stateHeadBihar.getId()),
                anyString(), isNull(), isNull(), eq("SUCCESS")
        );
    }

    @Test
    @DisplayName("Map Distributor to Super Distributor - Should preserve Retailers and inherit SD Employee")
    void testMapDistributorToSuperDistributor_InheritsSuperDistributorEmployee() {
        superDistributorUser.setOnboardedByEmployeeId(nationalHead.getId());
        superDistributorUser.setOnboardedByEmployeeCode(nationalHead.getEmployeeCode());
        retailerUser.setParentUser(distributorUser);

        when(userRepository.findById(distributorUser.getId())).thenReturn(Optional.of(distributorUser));
        when(userRepository.findById(superDistributorUser.getId())).thenReturn(Optional.of(superDistributorUser));
        when(employeeRepository.findById(nationalHead.getId())).thenReturn(Optional.of(nationalHead));
        when(userRepository.findByParentUserIdInWithParentAndRoles(List.of(distributorUser.getId())))
                .thenReturn(List.of(retailerUser));
        when(userRepository.findByParentUserIdInWithParentAndRoles(List.of(retailerUser.getId())))
                .thenReturn(Collections.emptyList());
        stubMappingSave(distributorUser.getId());

        UserMappingRequest req = UserMappingRequest.builder()
                .userId(distributorUser.getId())
                .sourceRole("DISTRIBUTOR")
                .targetRole("SUPER_DISTRIBUTOR")
                .targetParentId(superDistributorUser.getId())
                .reason("Assign under Bihar SD")
                .build();

        UserMappingResponseDto res = userMappingService.mapUser(req, adminPrincipal);

        assertThat(res.getParentRole()).isEqualTo("SUPER_DISTRIBUTOR");
        assertThat(res.getDownlinePreservedCount()).isEqualTo(1L);
        assertThat(distributorUser.getParentUser()).isEqualTo(superDistributorUser);
        assertThat(distributorUser.getOnboardedByEmployeeId()).isEqualTo(nationalHead.getId());
        assertThat(retailerUser.getParentUser()).isEqualTo(distributorUser);
        assertThat(retailerUser.getOnboardedByEmployeeId()).isEqualTo(nationalHead.getId());

        verify(employeeAuditService).log(
                eq(nationalHead), eq("ADMIN"), any(), eq("admin"),
                eq("USER_INHERITED_BY_EMPLOYEE"), eq(distributorUser.getId()), eq(nationalHead.getId()),
                anyString(), isNull(), isNull(), eq("SUCCESS")
        );
    }

    @Test
    @DisplayName("Map Distributor to Employee - Should keep connected Retailers attached while propagating Employee")
    void testMapDistributorToEmployee_PreservesConnectedRetailerAndPropagatesEmployee() {
        retailerUser.setParentUser(distributorUser);
        EmployeeScope patnaScope = buildScope(zonalHeadPatna, EmployeeScopeType.ZONE, "Bihar", "Patna Zone");

        when(userRepository.findById(distributorUser.getId())).thenReturn(Optional.of(distributorUser));
        when(employeeRepository.findById(zonalHeadPatna.getId())).thenReturn(Optional.of(zonalHeadPatna));
        when(employeeScopeRepository.findByEmployeeId(zonalHeadPatna.getId())).thenReturn(List.of(patnaScope));
        when(employeeScopeService.isUserInEmployeeScope(distributorUser, zonalHeadPatna, List.of(patnaScope)))
                .thenReturn(true);
        when(userRepository.findByParentUserIdInWithParentAndRoles(List.of(distributorUser.getId())))
                .thenReturn(List.of(retailerUser));
        when(userRepository.findByParentUserIdInWithParentAndRoles(List.of(retailerUser.getId())))
                .thenReturn(Collections.emptyList());
        stubMappingSave(distributorUser.getId());

        UserMappingRequest req = UserMappingRequest.builder()
                .userId(distributorUser.getId())
                .sourceRole("DISTRIBUTOR")
                .targetRole("EMPLOYEE")
                .targetParentId(zonalHeadPatna.getId())
                .reason("Patna zone distributor mapping")
                .build();

        UserMappingResponseDto res = userMappingService.mapUser(req, adminPrincipal);

        assertThat(res.getUserRole()).isEqualTo("DISTRIBUTOR");
        assertThat(res.getParentRole()).isEqualTo("EMPLOYEE");
        assertThat(res.getParentSubRole()).isEqualTo("Zonal Head");
        assertThat(res.getDownlinePreservedCount()).isEqualTo(1L);
        assertThat(distributorUser.getParentUser()).isNull();
        assertThat(distributorUser.getOnboardedByEmployeeId()).isEqualTo(zonalHeadPatna.getId());
        assertThat(retailerUser.getParentUser()).isEqualTo(distributorUser);
        assertThat(retailerUser.getOnboardedByEmployeeId()).isEqualTo(zonalHeadPatna.getId());
        assertThat(retailerUser.getOnboardedByEmployeeCode()).isEqualTo("EMP-ZH-PAT01");
    }

    @Test
    @DisplayName("Map Super Distributor to Admin - Should clear Employee linkage across SD, Distributor, and Retailer")
    void testMapSuperDistributorToAdmin_ClearsChainEmployeeLinkageWhilePreservingHierarchy() {
        superDistributorUser.setOnboardedByEmployeeId(nationalHead.getId());
        superDistributorUser.setOnboardedByEmployeeCode(nationalHead.getEmployeeCode());
        distributorUser.setParentUser(superDistributorUser);
        distributorUser.setOnboardedByEmployeeId(nationalHead.getId());
        retailerUser.setParentUser(distributorUser);
        retailerUser.setOnboardedByEmployeeId(nationalHead.getId());

        when(userRepository.findById(superDistributorUser.getId())).thenReturn(Optional.of(superDistributorUser));
        when(employeeRepository.findById(nationalHead.getId())).thenReturn(Optional.of(nationalHead));
        when(userRepository.findByParentUserIdInWithParentAndRoles(List.of(superDistributorUser.getId())))
                .thenReturn(List.of(distributorUser));
        when(userRepository.findByParentUserIdInWithParentAndRoles(List.of(distributorUser.getId())))
                .thenReturn(List.of(retailerUser));
        when(userRepository.findByParentUserIdInWithParentAndRoles(List.of(retailerUser.getId())))
                .thenReturn(Collections.emptyList());
        stubMappingSave(superDistributorUser.getId());

        UserMappingRequest req = UserMappingRequest.builder()
                .userId(superDistributorUser.getId())
                .sourceRole("SUPER_DISTRIBUTOR")
                .targetRole("ADMIN")
                .build();

        UserMappingResponseDto res = userMappingService.mapUser(req, adminPrincipal);

        assertThat(res.getUserRole()).isEqualTo("SUPER_DISTRIBUTOR");
        assertThat(res.getParentRole()).isEqualTo("ADMIN");
        assertThat(res.getDownlinePreservedCount()).isEqualTo(2L);
        assertThat(superDistributorUser.getParentUser()).isEqualTo(adminUser);
        assertThat(superDistributorUser.getOnboardedByEmployeeId()).isNull();
        assertThat(distributorUser.getParentUser()).isEqualTo(superDistributorUser);
        assertThat(distributorUser.getOnboardedByEmployeeId()).isNull();
        assertThat(retailerUser.getParentUser()).isEqualTo(distributorUser);
        assertThat(retailerUser.getOnboardedByEmployeeId()).isNull();
    }

    @Test
    @DisplayName("Map Super Distributor to Employee - Should propagate Employee to SD -> Distributor -> Retailer chain")
    void testMapSuperDistributorToEmployee_PropagatesToDistributorAndRetailerChain() {
        distributorUser.setParentUser(superDistributorUser);
        retailerUser.setParentUser(distributorUser);
        EmployeeScope biharScope = buildScope(stateHeadBihar, EmployeeScopeType.STATE, "Bihar", null);

        when(userRepository.findById(superDistributorUser.getId())).thenReturn(Optional.of(superDistributorUser));
        when(employeeRepository.findById(stateHeadBihar.getId())).thenReturn(Optional.of(stateHeadBihar));
        when(employeeScopeRepository.findByEmployeeId(stateHeadBihar.getId())).thenReturn(List.of(biharScope));
        when(employeeScopeService.isUserInEmployeeScope(superDistributorUser, stateHeadBihar, List.of(biharScope)))
                .thenReturn(true);
        when(userRepository.findByParentUserIdInWithParentAndRoles(List.of(superDistributorUser.getId())))
                .thenReturn(List.of(distributorUser));
        when(userRepository.findByParentUserIdInWithParentAndRoles(List.of(distributorUser.getId())))
                .thenReturn(List.of(retailerUser));
        when(userRepository.findByParentUserIdInWithParentAndRoles(List.of(retailerUser.getId())))
                .thenReturn(Collections.emptyList());
        stubMappingSave(superDistributorUser.getId());

        UserMappingRequest req = UserMappingRequest.builder()
                .userId(superDistributorUser.getId())
                .sourceRole("SUPER_DISTRIBUTOR")
                .targetRole("EMPLOYEE")
                .targetParentId(stateHeadBihar.getId())
                .reason("State Head assigned over SD network")
                .build();

        UserMappingResponseDto res = userMappingService.mapUser(req, adminPrincipal);

        assertThat(res.getUserRole()).isEqualTo("SUPER_DISTRIBUTOR");
        assertThat(res.getParentRole()).isEqualTo("EMPLOYEE");
        assertThat(res.getDownlinePreservedCount()).isEqualTo(2L);
        assertThat(superDistributorUser.getOnboardedByEmployeeId()).isEqualTo(stateHeadBihar.getId());
        assertThat(distributorUser.getParentUser()).isEqualTo(superDistributorUser);
        assertThat(distributorUser.getOnboardedByEmployeeId()).isEqualTo(stateHeadBihar.getId());
        assertThat(retailerUser.getParentUser()).isEqualTo(distributorUser);
        assertThat(retailerUser.getOnboardedByEmployeeId()).isEqualTo(stateHeadBihar.getId());
    }

    @Test
    @DisplayName("Search Users By Role (User ID & Downlines) - Should return owner and downline counts")
    void testSearchUsersByRole_ByUserIdAndDownlineCounts() {
        distributorUser.setOnboardedByEmployeeId(stateHeadBihar.getId());
        distributorUser.setOnboardedByEmployeeCode(stateHeadBihar.getEmployeeCode());
        retailerUser.setParentUser(distributorUser);
        Pageable pageable = PageRequest.of(0, 10);

        when(userRepository.findByRoleAndSearch(RoleName.DISTRIBUTOR, distributorUser.getId().toString(), pageable))
                .thenReturn(new PageImpl<>(List.of(distributorUser), pageable, 1));
        when(employeeRepository.findAllById(Set.of(stateHeadBihar.getId()))).thenReturn(List.of(stateHeadBihar));
        when(userRepository.findByParentUserIdInWithParentAndRoles(List.of(distributorUser.getId())))
                .thenReturn(List.of(retailerUser));

        Page<UserMappingSearchDto> result = userMappingService.searchUsersByRole(
                "DISTRIBUTOR", distributorUser.getId().toString(), pageable
        );

        assertThat(result.getContent()).hasSize(1);
        UserMappingSearchDto dto = result.getContent().get(0);
        assertThat(dto.getId()).isEqualTo(distributorUser.getId());
        assertThat(dto.getRole()).isEqualTo("DISTRIBUTOR");
        assertThat(dto.getCurrentOwnerRole()).isEqualTo("EMPLOYEE");
        assertThat(dto.getCurrentOwnerSubRole()).isEqualTo("State Head");
        assertThat(dto.getAssignedEmployeeCode()).isEqualTo("EMP-SH-BR01");
        assertThat(dto.getDownlineRetailerCount()).isEqualTo(1L);
        assertThat(dto.getDownlineDistributorCount()).isZero();
    }

    @Test
    @DisplayName("Search Employees - Should mark Bihar State Head eligible and Maharashtra State Head ineligible for Bihar user")
    void testSearchEmployees_WithRoleFilterAndTerritoryEligibility() {
        Pageable pageable = PageRequest.of(0, 10);
        EmployeeScope biharScope = buildScope(stateHeadBihar, EmployeeScopeType.STATE, "Bihar", null);
        EmployeeScope mhScope = buildScope(stateHeadMaharashtra, EmployeeScopeType.STATE, "Maharashtra", null);

        when(employeeRepository.findActiveForMappingSearch(EmployeeRole.STATE_HEADER, "", pageable))
                .thenReturn(new PageImpl<>(List.of(stateHeadBihar, stateHeadMaharashtra), pageable, 2));
        when(employeeScopeRepository.findByEmployeeIdIn(List.of(stateHeadBihar.getId(), stateHeadMaharashtra.getId())))
                .thenReturn(List.of(biharScope, mhScope));
        when(employeeRepository.findAllById(Set.of(nationalHead.getId()))).thenReturn(List.of(nationalHead));
        when(userRepository.findById(retailerUser.getId())).thenReturn(Optional.of(retailerUser));
        when(employeeScopeService.isUserInEmployeeScope(retailerUser, stateHeadBihar, List.of(biharScope))).thenReturn(true);
        when(employeeScopeService.isUserInEmployeeScope(retailerUser, stateHeadMaharashtra, List.of(mhScope))).thenReturn(false);

        Page<EmployeeMappingSearchDto> result = userMappingService.searchEmployees(
                "", "STATE_HEADER", retailerUser.getId(), pageable
        );

        assertThat(result.getContent()).hasSize(2);
        assertThat(result.getContent().get(0).getEmployeeCode()).isEqualTo("EMP-SH-BR01");
        assertThat(result.getContent().get(0).getTerritoryEligible()).isTrue();
        assertThat(result.getContent().get(0).getReportingManagerCode()).isEqualTo("EMP-NH-001");

        assertThat(result.getContent().get(1).getEmployeeCode()).isEqualTo("EMP-SH-MH01");
        assertThat(result.getContent().get(1).getTerritoryEligible()).isFalse();
        assertThat(result.getContent().get(1).getEligibilityReason()).contains("outside");
    }

    @Test
    @DisplayName("Reassignment from Employee A to Employee B - Should update audit history and notify both employees")
    void testReassignment_FromEmployeeAToEmployeeB_RevokesOldAndAuditsBoth() {
        retailerUser.setOnboardedByEmployeeId(stateHeadBihar.getId());
        retailerUser.setOnboardedByEmployeeCode(stateHeadBihar.getEmployeeCode());
        retailerUser.setAddedByRole("EMPLOYEE");
        retailerUser.setAddedByName(stateHeadBihar.getFullName());

        EmployeeScope patnaScope = buildScope(zonalHeadPatna, EmployeeScopeType.ZONE, "Bihar", "Patna Zone");
        UserMapping oldActive = UserMapping.builder()
                .id(UUID.randomUUID())
                .user(retailerUser)
                .status("ACTIVE")
                .build();

        when(userRepository.findById(retailerUser.getId())).thenReturn(Optional.of(retailerUser));
        when(employeeRepository.findById(stateHeadBihar.getId())).thenReturn(Optional.of(stateHeadBihar));
        when(employeeRepository.findById(zonalHeadPatna.getId())).thenReturn(Optional.of(zonalHeadPatna));
        when(employeeScopeRepository.findByEmployeeId(zonalHeadPatna.getId())).thenReturn(List.of(patnaScope));
        when(employeeScopeService.isUserInEmployeeScope(retailerUser, zonalHeadPatna, List.of(patnaScope))).thenReturn(true);
        when(userRepository.findByUsername("admin")).thenReturn(Optional.of(adminUser));
        when(userMappingRepository.findAllByUserIdAndStatus(retailerUser.getId(), "ACTIVE")).thenReturn(List.of(oldActive));
        when(userMappingRepository.save(any(UserMapping.class))).thenAnswer(inv -> {
            UserMapping um = inv.getArgument(0);
            if (um.getId() == null) um.setId(UUID.randomUUID());
            um.setCreatedAt(Instant.now());
            return um;
        });

        UserMappingRequest req = UserMappingRequest.builder()
                .userId(retailerUser.getId())
                .sourceRole("RETAILER")
                .targetRole("EMPLOYEE")
                .targetParentId(zonalHeadPatna.getId())
                .reason("Handover to Patna Zonal Head")
                .build();

        userMappingService.mapUser(req, adminPrincipal);

        assertThat(oldActive.getStatus()).isEqualTo("SUPERSEDED");
        assertThat(retailerUser.getOnboardedByEmployeeId()).isEqualTo(zonalHeadPatna.getId());

        ArgumentCaptor<UserMapping> mappingCaptor = ArgumentCaptor.forClass(UserMapping.class);
        verify(userMappingRepository, times(2)).save(mappingCaptor.capture());
        UserMapping created = mappingCaptor.getAllValues().get(1);
        assertThat(created.getActionType()).isEqualTo("REMAPPING");
        assertThat(created.getPreviousParentEmployee()).isEqualTo(stateHeadBihar);
        assertThat(created.getNewParentEmployee()).isEqualTo(zonalHeadPatna);

        verify(employeeAuditService).log(
                eq(stateHeadBihar), eq("ADMIN"), any(), eq("admin"),
                eq("USER_UNMAPPED_FROM_EMPLOYEE"), eq(retailerUser.getId()), eq(stateHeadBihar.getId()),
                anyString(), isNull(), isNull(), eq("SUCCESS")
        );
        verify(employeeAuditService).log(
                eq(zonalHeadPatna), eq("ADMIN"), any(), eq("admin"),
                eq("USER_MAPPED_TO_EMPLOYEE"), eq(retailerUser.getId()), eq(zonalHeadPatna.getId()),
                anyString(), isNull(), isNull(), eq("SUCCESS")
        );
    }

    @Test
    @DisplayName("Forbidden Mapping Combinations & Admin User Protection - Should reject invalid hierarchy pairs")
    void testMapUser_ForbiddenCombinations_Rejected() {
        when(userRepository.findById(distributorUser.getId())).thenReturn(Optional.of(distributorUser));
        when(userRepository.findById(superDistributorUser.getId())).thenReturn(Optional.of(superDistributorUser));
        when(userRepository.findById(adminUser.getId())).thenReturn(Optional.of(adminUser));

        assertThatThrownBy(() -> userMappingService.mapUser(UserMappingRequest.builder()
                .userId(distributorUser.getId())
                .targetRole("DISTRIBUTOR")
                .targetParentId(UUID.randomUUID())
                .build(), adminPrincipal))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Invalid mapping combination");

        assertThatThrownBy(() -> userMappingService.mapUser(UserMappingRequest.builder()
                .userId(superDistributorUser.getId())
                .targetRole("DISTRIBUTOR")
                .targetParentId(distributorUser.getId())
                .build(), adminPrincipal))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Invalid mapping combination");

        assertThatThrownBy(() -> userMappingService.mapUser(UserMappingRequest.builder()
                .userId(superDistributorUser.getId())
                .targetRole("SUPER_DISTRIBUTOR")
                .targetParentId(UUID.randomUUID())
                .build(), adminPrincipal))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Invalid mapping combination");

        assertThatThrownBy(() -> userMappingService.mapUser(UserMappingRequest.builder()
                .userId(adminUser.getId())
                .targetRole("EMPLOYEE")
                .targetParentId(nationalHead.getId())
                .build(), adminPrincipal))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Admin accounts cannot be reassigned");
    }

    @Test
    @DisplayName("Role Spoofing Mismatch & Non-Admin Security - Should reject manipulated sourceRole or non-admin actor")
    void testMapUser_RoleSpoofingAndNonAdmin_Rejected() {
        when(userRepository.findById(retailerUser.getId())).thenReturn(Optional.of(retailerUser));

        UserMappingRequest spoofedReq = UserMappingRequest.builder()
                .userId(retailerUser.getId())
                .sourceRole("SUPER_DISTRIBUTOR")
                .targetRole("ADMIN")
                .build();

        assertThatThrownBy(() -> userMappingService.mapUser(spoofedReq, adminPrincipal))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("User role mismatch");

        JwtPrincipal empPrincipal = new JwtPrincipal(UUID.randomUUID().toString(), "nh_india", List.of("ROLE_EMPLOYEE"));
        UserMappingRequest validReq = UserMappingRequest.builder()
                .userId(retailerUser.getId())
                .targetRole("ADMIN")
                .build();

        assertThatThrownBy(() -> userMappingService.mapUser(validReq, empPrincipal))
                .isInstanceOf(AccessDeniedException.class);

        when(userRepository.findByUsername("admin")).thenReturn(Optional.of(retailerUser));
        assertThatThrownBy(() -> userMappingService.mapUser(validReq, adminPrincipal))
                .isInstanceOf(AccessDeniedException.class);
    }

    @Test
    @DisplayName("Inactive Employee, Out-of-Territory Scope, and Duplicate Employee Mapping - Should throw expected exceptions")
    void testMapUser_EmployeeValidationGuards_Rejected() {
        when(userRepository.findById(retailerUser.getId())).thenReturn(Optional.of(retailerUser));

        stateHeadMaharashtra.setStatus(EmployeeStatus.SUSPENDED);
        when(employeeRepository.findById(stateHeadMaharashtra.getId())).thenReturn(Optional.of(stateHeadMaharashtra));
        assertThatThrownBy(() -> userMappingService.mapUser(UserMappingRequest.builder()
                .userId(retailerUser.getId())
                .targetRole("EMPLOYEE")
                .targetParentId(stateHeadMaharashtra.getId())
                .build(), adminPrincipal))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("inactive or suspended Employee");

        stateHeadMaharashtra.setStatus(EmployeeStatus.ACTIVE);
        EmployeeScope mhScope = buildScope(stateHeadMaharashtra, EmployeeScopeType.STATE, "Maharashtra", null);
        when(employeeScopeRepository.findByEmployeeId(stateHeadMaharashtra.getId())).thenReturn(List.of(mhScope));
        when(employeeScopeService.isUserInEmployeeScope(retailerUser, stateHeadMaharashtra, List.of(mhScope)))
                .thenReturn(false);

        assertThatThrownBy(() -> userMappingService.mapUser(UserMappingRequest.builder()
                .userId(retailerUser.getId())
                .targetRole("EMPLOYEE")
                .targetParentId(stateHeadMaharashtra.getId())
                .build(), adminPrincipal))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("outside Manoj State Head MH's assigned State Head territory");

        retailerUser.setParentUser(null);
        retailerUser.setOnboardedByEmployeeId(nationalHead.getId());
        when(employeeRepository.findById(nationalHead.getId())).thenReturn(Optional.of(nationalHead));
        assertThatThrownBy(() -> userMappingService.mapUser(UserMappingRequest.builder()
                .userId(retailerUser.getId())
                .targetRole("EMPLOYEE")
                .targetParentId(nationalHead.getId())
                .build(), adminPrincipal))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("already mapped directly under the selected Employee");
    }

    @Test
    @DisplayName("Get Mapping Details - Should return employee owner info and connected downline counts")
    void testGetMappingDetails_ReturnsEmployeeOwnerAndDownlineCounts() {
        superDistributorUser.setOnboardedByEmployeeId(stateHeadBihar.getId());
        superDistributorUser.setOnboardedByEmployeeCode(stateHeadBihar.getEmployeeCode());
        distributorUser.setParentUser(superDistributorUser);
        retailerUser.setParentUser(distributorUser);

        when(userRepository.findById(superDistributorUser.getId())).thenReturn(Optional.of(superDistributorUser));
        when(employeeRepository.findById(stateHeadBihar.getId())).thenReturn(Optional.of(stateHeadBihar));
        when(userRepository.findByParentUserIdInWithParentAndRoles(List.of(superDistributorUser.getId())))
                .thenReturn(List.of(distributorUser));
        when(userRepository.findByParentUserIdInWithParentAndRoles(List.of(distributorUser.getId())))
                .thenReturn(List.of(retailerUser));
        when(userRepository.findByParentUserIdInWithParentAndRoles(List.of(retailerUser.getId())))
                .thenReturn(Collections.emptyList());
        when(userMappingRepository.findTopByUserIdAndStatusOrderByCreatedAtDesc(superDistributorUser.getId(), "ACTIVE"))
                .thenReturn(Optional.empty());
        when(userMappingRepository.findHistoryWithFilters(superDistributorUser.getId(), null, Pageable.unpaged()))
                .thenReturn(new PageImpl<>(List.of(new UserMapping())));

        UserMappingDetailDto detail = userMappingService.getMappingDetails(superDistributorUser.getId());

        assertThat(detail.getUserRole()).isEqualTo("SUPER_DISTRIBUTOR");
        assertThat(detail.getCurrentOwnerRole()).isEqualTo("EMPLOYEE");
        assertThat(detail.getCurrentOwnerSubRole()).isEqualTo("State Head");
        assertThat(detail.getCurrentOwnerTerritory()).isEqualTo("Bihar");
        assertThat(detail.getAssignedEmployeeCode()).isEqualTo("EMP-SH-BR01");
        assertThat(detail.getDownlineDistributorCount()).isEqualTo(1L);
        assertThat(detail.getDownlineRetailerCount()).isEqualTo(1L);
        assertThat(detail.getMappingHistoryCount()).isEqualTo(1);
    }
}
