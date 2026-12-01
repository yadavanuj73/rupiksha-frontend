package com.rupiksha.backend.service.impl;

import com.rupiksha.backend.api.dto.EmployeeDtos;
import com.rupiksha.backend.api.dto.UserMappingDtos.*;
import com.rupiksha.backend.domain.*;
import com.rupiksha.backend.repository.EmployeeRepository;
import com.rupiksha.backend.repository.EmployeeScopeRepository;
import com.rupiksha.backend.repository.UserMappingRepository;
import com.rupiksha.backend.repository.UserRepository;
import com.rupiksha.backend.security.JwtPrincipal;
import com.rupiksha.backend.service.EmployeeAuditService;
import com.rupiksha.backend.service.EmployeeScopeService;
import com.rupiksha.backend.service.UserMappingService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.*;
import java.util.stream.Collectors;

@Slf4j
@Service
public class UserMappingServiceImpl implements UserMappingService {

    private static final int MAX_HIERARCHY_DEPTH = 10;

    private final UserRepository userRepository;
    private final UserMappingRepository userMappingRepository;
    private final EmployeeRepository employeeRepository;
    private final EmployeeScopeRepository employeeScopeRepository;
    private final EmployeeScopeService employeeScopeService;
    private final EmployeeAuditService employeeAuditService;

    @Autowired
    public UserMappingServiceImpl(
            UserRepository userRepository,
            UserMappingRepository userMappingRepository,
            EmployeeRepository employeeRepository,
            EmployeeScopeRepository employeeScopeRepository,
            EmployeeScopeService employeeScopeService,
            EmployeeAuditService employeeAuditService
    ) {
        this.userRepository = userRepository;
        this.userMappingRepository = userMappingRepository;
        this.employeeRepository = employeeRepository;
        this.employeeScopeRepository = employeeScopeRepository;
        this.employeeScopeService = employeeScopeService;
        this.employeeAuditService = employeeAuditService;
    }

    @Deprecated
    public UserMappingServiceImpl(UserRepository userRepository, UserMappingRepository userMappingRepository) {
        this(userRepository, userMappingRepository, null, null, null, null);
    }

    @Override
    @Transactional(readOnly = true)
    public Page<UserMappingSearchDto> searchRetailers(String query, Pageable pageable) {
        return searchUsersByRole("RETAILER", query, pageable);
    }

    @Override
    @Transactional(readOnly = true)
    public Page<UserMappingSearchDto> searchUsersByRole(String roleRaw, String query, Pageable pageable) {
        RoleName roleName = parseSourceUserRole(roleRaw);
        String cleanQuery = sanitizeQuery(query);
        Page<User> users = userRepository.findByRoleAndSearch(roleName, cleanQuery, pageable);
        Map<UUID, Employee> empCache = loadEmployeeCacheForUsers(users.getContent());
        Map<UUID, List<User>> childrenByParent = loadDirectChildrenMap(users.getContent(), roleName);
        return users.map(u -> toSearchDto(u, roleName.name(), empCache, childrenByParent));
    }

    @Override
    @Transactional(readOnly = true)
    public Page<UserMappingSearchDto> searchDistributors(String query, Pageable pageable) {
        String cleanQuery = sanitizeQuery(query);
        Page<User> users = userRepository.findEligibleParentsByRoleAndSearch(RoleName.DISTRIBUTOR, cleanQuery, pageable);
        Map<UUID, Employee> empCache = loadEmployeeCacheForUsers(users.getContent());
        return users.map(u -> toSearchDto(u, "DISTRIBUTOR", empCache, Collections.emptyMap()));
    }

    @Override
    @Transactional(readOnly = true)
    public Page<UserMappingSearchDto> searchSuperDistributors(String query, Pageable pageable) {
        String cleanQuery = sanitizeQuery(query);
        Page<User> users = userRepository.findEligibleParentsByRoleAndSearch(RoleName.SUPER_DISTRIBUTOR, cleanQuery, pageable);
        Map<UUID, Employee> empCache = loadEmployeeCacheForUsers(users.getContent());
        return users.map(u -> toSearchDto(u, "SUPER_DISTRIBUTOR", empCache, Collections.emptyMap()));
    }

    @Override
    @Transactional(readOnly = true)
    public Page<EmployeeMappingSearchDto> searchEmployees(
            String query,
            String employeeRoleRaw,
            UUID sourceUserId,
            Pageable pageable
    ) {
        if (employeeRepository == null) {
            return Page.empty(pageable);
        }

        EmployeeRole roleFilter = null;
        if (employeeRoleRaw != null && !employeeRoleRaw.isBlank() && !"ALL".equalsIgnoreCase(employeeRoleRaw.trim())) {
            roleFilter = EmployeeRole.fromString(employeeRoleRaw);
        }

        String cleanQuery = sanitizeQuery(query);
        Page<Employee> empPage = employeeRepository.findActiveForMappingSearch(roleFilter, cleanQuery, pageable);
        List<Employee> employees = empPage.getContent();
        if (employees.isEmpty()) {
            return Page.empty(pageable);
        }

        List<UUID> empIds = employees.stream().map(Employee::getId).toList();
        Map<UUID, List<EmployeeScope>> scopesByEmp = employeeScopeRepository != null
                ? employeeScopeRepository.findByEmployeeIdIn(empIds).stream()
                        .collect(Collectors.groupingBy(s -> s.getEmployee().getId()))
                : Collections.emptyMap();

        Set<UUID> mgrIds = employees.stream()
                .map(Employee::getReportingManagerId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
        Map<UUID, Employee> mgrMap = mgrIds.isEmpty()
                ? Collections.emptyMap()
                : employeeRepository.findAllById(mgrIds).stream()
                        .collect(Collectors.toMap(Employee::getId, e -> e));

        User targetUser = sourceUserId != null ? userRepository.findById(sourceUserId).orElse(null) : null;

        return empPage.map(emp -> {
            List<EmployeeScope> empScopes = scopesByEmp.getOrDefault(emp.getId(), List.of());
            Employee mgr = emp.getReportingManagerId() != null ? mgrMap.get(emp.getReportingManagerId()) : null;
            List<EmployeeDtos.ScopeItem> scopeItems = empScopes.stream()
                    .map(s -> new EmployeeDtos.ScopeItem(
                            s.getScopeType() != null ? s.getScopeType().name() : null,
                            s.getStateName(),
                            s.getZoneName(),
                            s.getCityOrDistrict()
                    ))
                    .toList();

            boolean eligible = true;
            String reasonNote;
            if (emp.getEmployeeRole() == EmployeeRole.NATIONAL_HEADER) {
                eligible = true;
                reasonNote = "All India territory (National Head)";
            } else if (empScopes.isEmpty()) {
                eligible = false;
                reasonNote = "No territory scope assigned to this employee";
            } else if (targetUser != null && employeeScopeService != null) {
                eligible = employeeScopeService.isUserInEmployeeScope(targetUser, emp, empScopes);
                if (eligible) {
                    reasonNote = "Territory match: " + formatLocationSummary(targetUser);
                } else {
                    reasonNote = buildTerritoryMismatchMessage(targetUser, emp);
                }
            } else {
                reasonNote = emp.getTerritoryLabel() != null && !emp.getTerritoryLabel().isBlank()
                        ? emp.getTerritoryLabel()
                        : emp.getEmployeeRole().getDisplayName();
            }

            return EmployeeMappingSearchDto.builder()
                    .id(emp.getId())
                    .employeeCode(emp.getEmployeeCode())
                    .username(emp.getUsername())
                    .fullName(emp.getFullName())
                    .mobile(emp.getMobile())
                    .email(emp.getEmail())
                    .employeeRole(emp.getEmployeeRole() != null ? emp.getEmployeeRole().name() : null)
                    .roleDisplayName(emp.getEmployeeRole() != null ? emp.getEmployeeRole().getDisplayName() : null)
                    .territoryLabel(emp.getTerritoryLabel())
                    .status(emp.getStatus() != null ? emp.getStatus().name() : "ACTIVE")
                    .reportingManagerName(mgr != null ? mgr.getFullName() : "Admin")
                    .reportingManagerCode(mgr != null ? mgr.getEmployeeCode() : "ADMIN")
                    .scopes(scopeItems)
                    .territoryEligible(eligible)
                    .eligibilityReason(reasonNote)
                    .build();
        });
    }

    @Override
    @Transactional
    public UserMappingResponseDto mapUser(UserMappingRequest request, JwtPrincipal adminPrincipal) {
        enforceAdminPrincipal(adminPrincipal);

        if (request == null) {
            throw new IllegalArgumentException("Mapping request payload is required.");
        }
        if (request.getUserId() != null && request.getRetailerId() != null
                && !request.getUserId().equals(request.getRetailerId())) {
            throw new IllegalArgumentException("Conflicting userId and retailerId provided in mapping request.");
        }
        UUID effectiveUserId = request.getUserId() != null ? request.getUserId() : request.getRetailerId();
        if (effectiveUserId == null) {
            throw new IllegalArgumentException("User ID is required.");
        }

        String targetRole = request.getTargetRole() != null
                ? request.getTargetRole().trim().toUpperCase(Locale.ROOT)
                : "";
        if (!Set.of("ADMIN", "DISTRIBUTOR", "SUPER_DISTRIBUTOR", "EMPLOYEE").contains(targetRole)) {
            throw new IllegalArgumentException(
                    "Invalid target role: " + targetRole + ". Must be ADMIN, DISTRIBUTOR, SUPER_DISTRIBUTOR, or EMPLOYEE."
            );
        }

        // 1. Fetch target user & derive authoritative role from DB (never trust frontend role)
        User targetUser = userRepository.findById(effectiveUserId)
                .orElseThrow(() -> new IllegalArgumentException("User not found with ID: " + effectiveUserId));

        if (hasRole(targetUser, RoleName.ADMIN)) {
            throw new IllegalArgumentException("Admin accounts cannot be reassigned via User Mapping.");
        }

        RoleName actualSourceRole = resolveMappableRole(targetUser);
        if (actualSourceRole == null) {
            throw new IllegalArgumentException("Selected user does not have a mappable role (Retailer, Distributor, or Super Distributor).");
        }

        if (request.getSourceRole() != null && !request.getSourceRole().isBlank()) {
            RoleName claimedRole = parseSourceUserRole(request.getSourceRole());
            if (claimedRole != actualSourceRole) {
                throw new IllegalArgumentException(
                        "User role mismatch: selected user has role " + actualSourceRole.name()
                                + ", not " + claimedRole.name() + "."
                );
            }
        }

        validatePermittedCombination(actualSourceRole, targetRole);

        // 2. Identify and verify authenticated Admin in DB
        User adminUser = resolveAndValidateAdminUser(adminPrincipal);

        // 3. Resolve Previous Parent & Employee Context
        User prevParentUser = targetUser.getParentUser();
        Employee prevDirectEmployee = resolveDirectEmployee(targetUser, prevParentUser);
        UUID prevEffectiveEmpId = resolveEffectiveEmployeeId(targetUser);

        String prevParentRole = resolvePreviousParentRole(targetUser, prevParentUser, prevDirectEmployee);
        String prevParentSubRole = prevDirectEmployee != null && prevDirectEmployee.getEmployeeRole() != null
                ? prevDirectEmployee.getEmployeeRole().name()
                : null;
        String prevParentName = prevParentUser != null
                ? prevParentUser.getFullName()
                : (prevDirectEmployee != null ? prevDirectEmployee.getFullName() : targetUser.getAddedByName());
        String prevParentPartyCode = prevParentUser != null
                ? prevParentUser.getPartyCode()
                : (prevDirectEmployee != null ? prevDirectEmployee.getEmployeeCode() : targetUser.getAddedByPartyCode());

        boolean hasNoPreviousParent = prevParentUser == null && prevDirectEmployee == null
                && (prevParentName == null || prevParentName.isBlank());
        String actionType = hasNoPreviousParent ? "INITIAL_MAPPING" : "REMAPPING";

        // 4. Validate and apply target mapping
        User newParentUser = null;
        Employee newDirectEmployee = null;
        String newParentSubRole = null;
        String newParentTerritory = null;
        UUID newEffectiveEmpId = null;
        String newEffectiveEmpCode = null;

        if ("ADMIN".equals(targetRole)) {
            boolean alreadyAdmin = prevDirectEmployee == null && targetUser.getOnboardedByEmployeeId() == null && (
                    (prevParentUser == null && ("ADMIN".equalsIgnoreCase(prevParentRole) || "Direct".equalsIgnoreCase(prevParentRole)))
                    || (prevParentUser != null && hasRole(prevParentUser, RoleName.ADMIN))
            );
            if (alreadyAdmin) {
                throw new IllegalStateException("This " + formatRoleDisplay(actualSourceRole) + " is already mapped under Admin.");
            }

            newParentUser = adminUser;
            targetUser.setParentUser(adminUser);
            targetUser.setAddedByUserRef(adminUser != null ? adminUser.getId().toString() : "admin");
            targetUser.setAddedByName(adminUser != null ? adminUser.getFullName() : "System Admin");
            targetUser.setAddedByPartyCode(adminUser != null && adminUser.getPartyCode() != null ? adminUser.getPartyCode() : "RPADM");
            targetUser.setAddedByRole("ADMIN");
            targetUser.setOnboardedByEmployeeId(null);
            targetUser.setOnboardedByEmployeeCode(null);

        } else if ("DISTRIBUTOR".equals(targetRole) || "SUPER_DISTRIBUTOR".equals(targetRole)) {
            RoleName expectedParentRole = RoleName.valueOf(targetRole);
            String label = formatRoleDisplay(expectedParentRole);

            if (request.getTargetParentId() == null) {
                throw new IllegalArgumentException(label + " ID is required when mapping under a " + label + ".");
            }
            if (targetUser.getId().equals(request.getTargetParentId())) {
                throw new IllegalArgumentException("Cannot map a user to themselves.");
            }

            User partnerParent = userRepository.findById(request.getTargetParentId())
                    .orElseThrow(() -> new IllegalArgumentException(label + " not found with ID: " + request.getTargetParentId()));

            if (!hasRole(partnerParent, expectedParentRole)) {
                throw new IllegalArgumentException("Target user does not have the " + targetRole + " role.");
            }
            if (partnerParent.getStatus() != UserStatus.ACTIVE && partnerParent.getStatus() != UserStatus.APPROVED) {
                throw new IllegalStateException("Cannot map under an inactive or rejected " + label + ".");
            }
            if (isAncestorOf(partnerParent, targetUser.getId())) {
                throw new IllegalStateException("Circular hierarchy relationship detected. Cannot map user under its own descendant.");
            }
            if (prevParentUser != null && prevParentUser.getId().equals(partnerParent.getId())) {
                throw new IllegalStateException("This user is already mapped under the selected user.");
            }

            Employee inheritedEmp = resolveEffectiveEmployee(partnerParent);
            newEffectiveEmpId = inheritedEmp != null ? inheritedEmp.getId() : partnerParent.getOnboardedByEmployeeId();
            newEffectiveEmpCode = inheritedEmp != null ? inheritedEmp.getEmployeeCode() : partnerParent.getOnboardedByEmployeeCode();

            newParentUser = partnerParent;
            targetUser.setParentUser(partnerParent);
            targetUser.setAddedByUserRef(partnerParent.getId().toString());
            targetUser.setAddedByName(partnerParent.getFullName());
            targetUser.setAddedByPartyCode(partnerParent.getPartyCode());
            targetUser.setAddedByRole(targetRole);
            targetUser.setOnboardedByEmployeeId(newEffectiveEmpId);
            targetUser.setOnboardedByEmployeeCode(newEffectiveEmpCode);

        } else { // EMPLOYEE
            if (request.getTargetParentId() == null) {
                throw new IllegalArgumentException("Employee ID is required when mapping under an Employee.");
            }
            if (employeeRepository == null) {
                throw new IllegalStateException("Employee repository is not configured.");
            }

            Employee targetEmployee = employeeRepository.findById(request.getTargetParentId())
                    .orElseThrow(() -> new IllegalArgumentException("Employee not found with ID: " + request.getTargetParentId()));

            if (targetEmployee.getEmployeeRole() == null) {
                throw new IllegalArgumentException("Selected employee does not have a valid hierarchy role.");
            }
            if (targetEmployee.getStatus() != EmployeeStatus.ACTIVE) {
                throw new IllegalStateException("Cannot map under an inactive or suspended Employee.");
            }
            if (prevParentUser == null && targetEmployee.getId().equals(targetUser.getOnboardedByEmployeeId())) {
                throw new IllegalStateException(
                        "This " + formatRoleDisplay(actualSourceRole) + " is already mapped directly under the selected Employee."
                );
            }

            List<EmployeeScope> empScopes = employeeScopeRepository != null
                    ? employeeScopeRepository.findByEmployeeId(targetEmployee.getId())
                    : List.of();
            if (targetEmployee.getEmployeeRole() != EmployeeRole.NATIONAL_HEADER) {
                if (empScopes == null || empScopes.isEmpty()) {
                    throw new IllegalStateException("Selected Employee does not have any assigned territory scope.");
                }
                if (employeeScopeService != null && !employeeScopeService.isUserInEmployeeScope(targetUser, targetEmployee, empScopes)) {
                    throw new IllegalArgumentException(buildTerritoryMismatchMessage(targetUser, targetEmployee));
                }
            }

            newDirectEmployee = targetEmployee;
            newParentSubRole = targetEmployee.getEmployeeRole().getDisplayName();
            newParentTerritory = targetEmployee.getTerritoryLabel();
            newEffectiveEmpId = targetEmployee.getId();
            newEffectiveEmpCode = targetEmployee.getEmployeeCode();

            targetUser.setParentUser(null);
            targetUser.setOnboardedByEmployeeId(targetEmployee.getId());
            targetUser.setOnboardedByEmployeeCode(targetEmployee.getEmployeeCode());
            targetUser.setAddedByUserRef(targetEmployee.getId().toString());
            targetUser.setAddedByName(targetEmployee.getFullName());
            targetUser.setAddedByPartyCode(targetEmployee.getEmployeeCode());
            targetUser.setAddedByRole("EMPLOYEE");
        }

        // 5. Save target user & propagate employee assignment atomically to connected partner downline
        userRepository.save(targetUser);
        long downlineCount = propagateEmployeeToDownlines(targetUser, newEffectiveEmpId, newEffectiveEmpCode);

        // 6. Supersede previous active mappings
        List<UserMapping> activeMappings = userMappingRepository.findAllByUserIdAndStatus(targetUser.getId(), "ACTIVE");
        for (UserMapping m : activeMappings) {
            m.setStatus("SUPERSEDED");
            userMappingRepository.save(m);
        }

        // 7. Record immutable audit entry
        String resolvedNewParentName = newDirectEmployee != null
                ? newDirectEmployee.getFullName()
                : (newParentUser != null ? newParentUser.getFullName() : "System Admin");
        String resolvedNewParentPartyCode = newDirectEmployee != null
                ? newDirectEmployee.getEmployeeCode()
                : (newParentUser != null ? newParentUser.getPartyCode() : "RPADM");

        UserMapping mapping = UserMapping.builder()
                .user(targetUser)
                .userRole(actualSourceRole.name())
                .previousParent(prevParentUser)
                .previousParentEmployee(prevDirectEmployee)
                .previousParentRole(prevParentRole)
                .previousParentSubRole(prevParentSubRole)
                .previousParentName(prevParentName)
                .previousParentPartyCode(prevParentPartyCode)
                .newParent(newParentUser)
                .newParentEmployee(newDirectEmployee)
                .newParentRole(targetRole)
                .newParentSubRole(newDirectEmployee != null && newDirectEmployee.getEmployeeRole() != null
                        ? newDirectEmployee.getEmployeeRole().name() : null)
                .newParentName(resolvedNewParentName)
                .newParentPartyCode(resolvedNewParentPartyCode)
                .actionType(actionType)
                .mappedByAdmin(adminUser)
                .mappedByAdminUsername(adminUser != null ? adminUser.getUsername() : "admin")
                .reason(request.getReason() != null ? request.getReason().trim() : null)
                .status("ACTIVE")
                .createdAt(Instant.now())
                .updatedAt(Instant.now())
                .build();

        UserMapping savedMapping = userMappingRepository.save(mapping);

        // 8. Record employee hierarchy audit events if applicable
        recordEmployeeAuditTrail(
                targetUser, actualSourceRole, prevEffectiveEmpId, prevDirectEmployee,
                newEffectiveEmpId, newDirectEmployee, adminUser, downlineCount, request.getReason()
        );

        UUID returnedParentId = newDirectEmployee != null
                ? newDirectEmployee.getId()
                : (newParentUser != null ? newParentUser.getId() : null);

        log.info("User mapping successful: {} {} ({}) mapped under {} ({}) by admin {}, downlines propagated={}",
                actualSourceRole.name(), targetUser.getUsername(), targetUser.getId(),
                targetRole, resolvedNewParentPartyCode,
                adminUser != null ? adminUser.getUsername() : "admin",
                downlineCount);

        return UserMappingResponseDto.builder()
                .mappingId(savedMapping.getId())
                .userId(targetUser.getId())
                .userRole(actualSourceRole.name())
                .userName(targetUser.getFullName())
                .userPartyCode(targetUser.getPartyCode())
                .userMobile(targetUser.getMobile())
                .retailerId(targetUser.getId())
                .retailerName(targetUser.getFullName())
                .retailerPartyCode(targetUser.getPartyCode())
                .retailerMobile(targetUser.getMobile())
                .parentRole(targetRole)
                .parentSubRole(newParentSubRole)
                .parentId(returnedParentId)
                .parentName(resolvedNewParentName)
                .parentPartyCode(resolvedNewParentPartyCode)
                .parentTerritory(newParentTerritory)
                .downlinePreservedCount(downlineCount)
                .message(formatRoleDisplay(actualSourceRole) + " mapped successfully under " + targetRole)
                .mappedAt(savedMapping.getCreatedAt())
                .build();
    }

    @Override
    @Transactional(readOnly = true)
    public UserMappingDetailDto getMappingDetails(UUID userId) {
        User targetUser = userRepository.findById(userId)
                .orElseThrow(() -> new IllegalArgumentException("User not found with ID: " + userId));

        RoleName sourceRole = resolveMappableRole(targetUser);
        Employee directEmp = resolveDirectEmployee(targetUser, targetUser.getParentUser());
        Employee effectiveEmp = directEmp != null ? directEmp : resolveEffectiveEmployee(targetUser);

        String ownerRole;
        String ownerSubRole = null;
        String ownerTerritory = null;
        String ownerName;
        String ownerPartyCode;
        String ownerMobile = null;
        UUID ownerId = null;

        if (targetUser.getParentUser() != null) {
            User p = targetUser.getParentUser();
            ownerId = p.getId();
            ownerName = p.getFullName();
            ownerPartyCode = p.getPartyCode() != null ? p.getPartyCode() : "—";
            ownerMobile = p.getMobile();
            ownerRole = resolvePrimaryPartnerRole(p);
        } else if (directEmp != null) {
            ownerId = directEmp.getId();
            ownerRole = "EMPLOYEE";
            ownerSubRole = directEmp.getEmployeeRole() != null ? directEmp.getEmployeeRole().getDisplayName() : null;
            ownerTerritory = directEmp.getTerritoryLabel();
            ownerName = directEmp.getFullName();
            ownerPartyCode = directEmp.getEmployeeCode();
            ownerMobile = directEmp.getMobile();
        } else {
            ownerRole = resolveOwnerRole(targetUser, Collections.emptyMap());
            ownerName = resolveOwnerName(targetUser, Collections.emptyMap());
            ownerPartyCode = resolveOwnerPartyCode(targetUser, Collections.emptyMap());
        }

        List<User> downlines = collectConnectedDownlines(targetUser);
        long distCount = downlines.stream().filter(d -> hasRole(d, RoleName.DISTRIBUTOR)).count();
        long retCount = downlines.stream().filter(d -> hasRole(d, RoleName.RETAILER)).count();

        Optional<UserMapping> active = userMappingRepository.findTopByUserIdAndStatusOrderByCreatedAtDesc(userId, "ACTIVE");
        Instant lastMappedAt = active.map(UserMapping::getCreatedAt).orElse(targetUser.getUpdatedAt());
        String lastMappedBy = active.map(UserMapping::getMappedByAdminUsername).orElse("System");
        int count = (int) userMappingRepository.findHistoryWithFilters(userId, null, Pageable.unpaged()).getTotalElements();

        return UserMappingDetailDto.builder()
                .userId(targetUser.getId())
                .userRole(sourceRole != null ? sourceRole.name() : "RETAILER")
                .retailerId(targetUser.getId())
                .retailerName(targetUser.getFullName())
                .partyCode(targetUser.getPartyCode())
                .mobile(targetUser.getMobile())
                .address(formatAddress(targetUser))
                .stateName(targetUser.getStateName())
                .city(targetUser.getCity())
                .zoneName(targetUser.getZoneName())
                .status(targetUser.getStatus() != null ? targetUser.getStatus().name() : "ACTIVE")
                .currentOwnerRole(ownerRole)
                .currentOwnerSubRole(ownerSubRole)
                .currentOwnerTerritory(ownerTerritory)
                .currentOwnerId(ownerId)
                .currentOwnerName(ownerName)
                .currentOwnerPartyCode(ownerPartyCode)
                .currentOwnerMobile(ownerMobile)
                .assignedEmployeeId(effectiveEmp != null ? effectiveEmp.getId() : targetUser.getOnboardedByEmployeeId())
                .assignedEmployeeName(effectiveEmp != null ? effectiveEmp.getFullName() : null)
                .assignedEmployeeCode(effectiveEmp != null ? effectiveEmp.getEmployeeCode() : targetUser.getOnboardedByEmployeeCode())
                .assignedEmployeeRole(effectiveEmp != null && effectiveEmp.getEmployeeRole() != null
                        ? effectiveEmp.getEmployeeRole().getDisplayName() : null)
                .downlineDistributorCount(distCount)
                .downlineRetailerCount(retCount)
                .lastMappedAt(lastMappedAt)
                .lastMappedByAdmin(lastMappedBy)
                .mappingHistoryCount(count)
                .build();
    }

    @Override
    @Transactional(readOnly = true)
    public Page<UserMappingTableItemDto> getCurrentMappingsList(String search, String roleFilter, Pageable pageable) {
        String cleanSearch = sanitizeQuery(search);
        Page<User> retailers = userRepository.findByRoleAndSearch(RoleName.RETAILER, cleanSearch, pageable);
        Map<UUID, Employee> empCache = loadEmployeeCacheForUsers(retailers.getContent());

        List<UserMappingTableItemDto> items = new ArrayList<>();
        for (User r : retailers.getContent()) {
            String mappedUnder;
            String parentName;
            String parentPartyCode;
            Instant mappingDate = r.getUpdatedAt() != null ? r.getUpdatedAt() : r.getCreatedAt();

            if (r.getParentUser() != null) {
                User p = r.getParentUser();
                mappedUnder = resolvePrimaryPartnerRole(p);
                parentName = p.getFullName();
                parentPartyCode = p.getPartyCode();
            } else if (r.getOnboardedByEmployeeId() != null) {
                Employee emp = empCache.get(r.getOnboardedByEmployeeId());
                mappedUnder = "EMPLOYEE";
                parentName = emp != null ? emp.getFullName() : (r.getAddedByName() != null ? r.getAddedByName() : "Employee");
                parentPartyCode = emp != null ? emp.getEmployeeCode() : (r.getOnboardedByEmployeeCode() != null ? r.getOnboardedByEmployeeCode() : "—");
            } else if (r.getAddedByRole() != null && !r.getAddedByRole().isBlank()) {
                mappedUnder = normalizeDisplayOwnerRole(r.getAddedByRole());
                parentName = r.getAddedByName() != null ? r.getAddedByName() : "Admin";
                parentPartyCode = r.getAddedByPartyCode() != null ? r.getAddedByPartyCode() : "—";
            } else {
                mappedUnder = "ADMIN";
                parentName = "Admin / Direct";
                parentPartyCode = "—";
            }

            Optional<UserMapping> activeMapping = userMappingRepository.findTopByUserIdAndStatusOrderByCreatedAtDesc(r.getId(), "ACTIVE");
            if (activeMapping.isPresent()) {
                UserMapping m = activeMapping.get();
                mappedUnder = m.getNewParentRole();
                parentName = m.getNewParentName();
                parentPartyCode = m.getNewParentPartyCode();
                mappingDate = m.getCreatedAt();
            }

            if (roleFilter != null && !roleFilter.isBlank() && !"ALL".equalsIgnoreCase(roleFilter)) {
                if (!mappedUnder.equalsIgnoreCase(roleFilter.trim())) {
                    continue;
                }
            }

            items.add(UserMappingTableItemDto.builder()
                    .id(r.getId())
                    .userId(r.getId())
                    .userRole("RETAILER")
                    .retailerId(r.getId())
                    .retailerName(r.getFullName())
                    .partyCode(r.getPartyCode())
                    .mobile(r.getMobile())
                    .address(formatAddress(r))
                    .mappedUnder(mappedUnder)
                    .parentName(parentName)
                    .parentPartyCode(parentPartyCode)
                    .mappingDate(mappingDate)
                    .status(r.getStatus() != null ? r.getStatus().name() : "ACTIVE")
                    .active(r.getStatus() == UserStatus.ACTIVE || r.getStatus() == UserStatus.APPROVED)
                    .build());
        }

        return new PageImpl<>(items, pageable, retailers.getTotalElements());
    }

    @Override
    @Transactional(readOnly = true)
    public Page<UserMappingHistoryDto> getMappingHistory(String search, UUID userId, Pageable pageable) {
        String cleanSearch = sanitizeQuery(search);
        Page<UserMapping> history = userMappingRepository.findHistoryWithFilters(userId, cleanSearch, pageable);
        return history.map(um -> {
            UUID mappedUserId = um.getUser() != null ? um.getUser().getId() : null;
            String mappedUserName = um.getUser() != null ? um.getUser().getFullName() : "—";
            String mappedUserPartyCode = um.getUser() != null ? um.getUser().getPartyCode() : "—";
            String mappedUserMobile = um.getUser() != null ? um.getUser().getMobile() : "—";
            String mappedUserRole = um.getUserRole() != null ? um.getUserRole() : "RETAILER";

            UUID prevPartnerId = um.getPreviousParent() != null ? um.getPreviousParent().getId() : null;
            UUID prevEmpId = um.getPreviousParentEmployee() != null ? um.getPreviousParentEmployee().getId() : null;
            UUID newPartnerId = um.getNewParent() != null ? um.getNewParent().getId() : null;
            UUID newEmpId = um.getNewParentEmployee() != null ? um.getNewParentEmployee().getId() : null;

            return UserMappingHistoryDto.builder()
                    .mappingId(um.getId())
                    .userId(mappedUserId)
                    .userRole(mappedUserRole)
                    .userName(mappedUserName)
                    .userPartyCode(mappedUserPartyCode)
                    .userMobile(mappedUserMobile)
                    .retailerId(mappedUserId)
                    .retailerName(mappedUserName)
                    .retailerPartyCode(mappedUserPartyCode)
                    .retailerMobile(mappedUserMobile)
                    .previousParentId(prevPartnerId != null ? prevPartnerId : prevEmpId)
                    .previousParentEmployeeId(prevEmpId)
                    .previousParentRole(um.getPreviousParentRole())
                    .previousParentSubRole(formatEmployeeSubRole(um.getPreviousParentSubRole()))
                    .previousParentName(um.getPreviousParentName())
                    .previousParentPartyCode(um.getPreviousParentPartyCode())
                    .newParentId(newPartnerId != null ? newPartnerId : newEmpId)
                    .newParentEmployeeId(newEmpId)
                    .newParentRole(um.getNewParentRole())
                    .newParentSubRole(formatEmployeeSubRole(um.getNewParentSubRole()))
                    .newParentName(um.getNewParentName())
                    .newParentPartyCode(um.getNewParentPartyCode())
                    .actionType(um.getActionType())
                    .mappedByAdminId(um.getMappedByAdmin() != null ? um.getMappedByAdmin().getId() : null)
                    .mappedByAdminUsername(um.getMappedByAdminUsername())
                    .reason(um.getReason())
                    .status(um.getStatus())
                    .createdAt(um.getCreatedAt())
                    .build();
        });
    }

    // ── Hierarchy Validation & Propagation Helpers ─────────────────────────────────────────

    private void enforceAdminPrincipal(JwtPrincipal adminPrincipal) {
        if (adminPrincipal != null && adminPrincipal.roles() != null && !adminPrincipal.roles().isEmpty()) {
            boolean hasAdminRole = adminPrincipal.roles().stream()
                    .anyMatch(r -> "ADMIN".equalsIgnoreCase(r)
                            || "ROLE_ADMIN".equalsIgnoreCase(r)
                            || "SUPER_ADMIN".equalsIgnoreCase(r)
                            || "ROLE_SUPER_ADMIN".equalsIgnoreCase(r));
            if (!hasAdminRole) {
                throw new AccessDeniedException("Only authorized Admin users can perform user mapping.");
            }
        }
    }

    private User resolveAndValidateAdminUser(JwtPrincipal principal) {
        User found = resolveAdminUser(principal);
        if (principal != null && found != null && !hasRole(found, RoleName.ADMIN)) {
            throw new AccessDeniedException("Only authorized Admin users can perform user mapping.");
        }
        return found;
    }

    private RoleName parseSourceUserRole(String raw) {
        if (raw == null || raw.isBlank()) {
            throw new IllegalArgumentException("User role is required.");
        }
        String norm = raw.trim().toUpperCase(Locale.ROOT).replace('-', '_').replace(' ', '_');
        return switch (norm) {
            case "RETAILER", "RETAILERS" -> RoleName.RETAILER;
            case "DISTRIBUTOR", "DISTRIBUTORS" -> RoleName.DISTRIBUTOR;
            case "SUPER_DISTRIBUTOR", "SUPERDISTRIBUTOR", "SUPER_DISTRIBUTORS" -> RoleName.SUPER_DISTRIBUTOR;
            default -> throw new IllegalArgumentException("Unsupported mappable user role: " + raw);
        };
    }

    private void validatePermittedCombination(RoleName sourceRole, String targetRole) {
        boolean permitted = switch (sourceRole) {
            case RETAILER -> Set.of("ADMIN", "DISTRIBUTOR", "SUPER_DISTRIBUTOR", "EMPLOYEE").contains(targetRole);
            case DISTRIBUTOR -> Set.of("ADMIN", "SUPER_DISTRIBUTOR", "EMPLOYEE").contains(targetRole);
            case SUPER_DISTRIBUTOR -> Set.of("ADMIN", "EMPLOYEE").contains(targetRole);
            default -> false;
        };
        if (!permitted) {
            throw new IllegalArgumentException(
                    "Invalid mapping combination: " + sourceRole.name() + " cannot be mapped under " + targetRole + "."
            );
        }
    }

    private RoleName resolveMappableRole(User user) {
        if (user == null || user.getRoles() == null) return null;
        if (hasRole(user, RoleName.SUPER_DISTRIBUTOR)) return RoleName.SUPER_DISTRIBUTOR;
        if (hasRole(user, RoleName.DISTRIBUTOR)) return RoleName.DISTRIBUTOR;
        if (hasRole(user, RoleName.RETAILER)) return RoleName.RETAILER;
        return null;
    }

    private boolean hasRole(User user, RoleName roleName) {
        return user != null && user.getRoles() != null
                && user.getRoles().stream().anyMatch(r -> r.getName() == roleName);
    }

    private String resolvePrimaryPartnerRole(User user) {
        if (hasRole(user, RoleName.ADMIN)) return "ADMIN";
        if (hasRole(user, RoleName.SUPER_DISTRIBUTOR)) return "SUPER_DISTRIBUTOR";
        if (hasRole(user, RoleName.DISTRIBUTOR)) return "DISTRIBUTOR";
        return user.getRoles().stream()
                .map(r -> r.getName().name())
                .findFirst()
                .orElse("DISTRIBUTOR");
    }

    private List<User> collectConnectedDownlines(User root) {
        if (root == null || root.getId() == null) {
            return Collections.emptyList();
        }
        List<User> allDownlines = new ArrayList<>();
        Set<UUID> visited = new HashSet<>();
        visited.add(root.getId());
        List<UUID> frontier = List.of(root.getId());
        int depth = 0;

        while (!frontier.isEmpty() && depth++ < MAX_HIERARCHY_DEPTH) {
            List<User> children = userRepository.findByParentUserIdInWithParentAndRoles(frontier);
            if (children == null || children.isEmpty()) {
                break;
            }
            List<UUID> nextFrontier = new ArrayList<>();
            for (User child : children) {
                if (child == null || child.getId() == null || !visited.add(child.getId())) {
                    continue;
                }
                if (hasRole(child, RoleName.ADMIN)) {
                    continue;
                }
                allDownlines.add(child);
                nextFrontier.add(child.getId());
            }
            frontier = nextFrontier;
        }
        return allDownlines;
    }

    private long propagateEmployeeToDownlines(User root, UUID employeeId, String employeeCode) {
        List<User> downlines = collectConnectedDownlines(root);
        if (downlines.isEmpty()) {
            return 0L;
        }
        List<User> toUpdate = new ArrayList<>();
        for (User child : downlines) {
            if (!Objects.equals(child.getOnboardedByEmployeeId(), employeeId)
                    || !Objects.equals(child.getOnboardedByEmployeeCode(), employeeCode)) {
                child.setOnboardedByEmployeeId(employeeId);
                child.setOnboardedByEmployeeCode(employeeCode);
                toUpdate.add(child);
            }
        }
        if (!toUpdate.isEmpty()) {
            userRepository.saveAll(toUpdate);
        }
        return downlines.size();
    }

    private Employee resolveDirectEmployee(User user, User partnerParent) {
        if (user == null || partnerParent != null || user.getOnboardedByEmployeeId() == null || employeeRepository == null) {
            return null;
        }
        return employeeRepository.findById(user.getOnboardedByEmployeeId()).orElse(null);
    }

    private UUID resolveEffectiveEmployeeId(User user) {
        if (user == null) return null;
        Set<UUID> visited = new HashSet<>();
        User current = user;
        int depth = 0;
        while (current != null && depth++ < MAX_HIERARCHY_DEPTH) {
            if (current.getOnboardedByEmployeeId() != null) {
                return current.getOnboardedByEmployeeId();
            }
            if (!visited.add(current.getId())) {
                break;
            }
            current = current.getParentUser();
        }
        return null;
    }

    private Employee resolveEffectiveEmployee(User user) {
        UUID empId = resolveEffectiveEmployeeId(user);
        if (empId == null || employeeRepository == null) {
            return null;
        }
        return employeeRepository.findById(empId).orElse(null);
    }

    private String resolvePreviousParentRole(User targetUser, User prevParent, Employee prevDirectEmp) {
        if (prevParent != null) {
            return resolvePrimaryPartnerRole(prevParent);
        }
        if (prevDirectEmp != null) {
            return "EMPLOYEE";
        }
        if (targetUser.getAddedByRole() != null && !targetUser.getAddedByRole().isBlank()) {
            return normalizeDisplayOwnerRole(targetUser.getAddedByRole());
        }
        return null;
    }

    private void recordEmployeeAuditTrail(
            User targetUser,
            RoleName sourceRole,
            UUID prevEffectiveEmpId,
            Employee prevDirectEmp,
            UUID newEffectiveEmpId,
            Employee newDirectEmp,
            User adminUser,
            long downlineCount,
            String reason
    ) {
        if (employeeAuditService == null) {
            return;
        }
        String actorId = adminUser != null ? adminUser.getId().toString() : null;
        String actorUsername = adminUser != null ? adminUser.getUsername() : "admin";

        if (prevEffectiveEmpId != null && !prevEffectiveEmpId.equals(newEffectiveEmpId)) {
            Employee oldEmp = prevDirectEmp != null ? prevDirectEmp
                    : (employeeRepository != null ? employeeRepository.findById(prevEffectiveEmpId).orElse(null) : null);
            if (oldEmp != null) {
                employeeAuditService.log(
                        oldEmp, "ADMIN", actorId, actorUsername,
                        "USER_UNMAPPED_FROM_EMPLOYEE", targetUser.getId(), oldEmp.getId(),
                        "Admin reassigned " + sourceRole.name() + " " + targetUser.getUsername()
                                + " (" + targetUser.getPartyCode() + ") away from employee " + oldEmp.getEmployeeCode()
                                + " (downlines=" + downlineCount + ")"
                                + (reason != null && !reason.isBlank() ? " - Reason: " + reason.trim() : ""),
                        null, null, "SUCCESS"
                );
            }
        }

        if (newDirectEmp != null) {
            employeeAuditService.log(
                    newDirectEmp, "ADMIN", actorId, actorUsername,
                    "USER_MAPPED_TO_EMPLOYEE", targetUser.getId(), newDirectEmp.getId(),
                    "Admin mapped " + sourceRole.name() + " " + targetUser.getUsername()
                            + " (" + targetUser.getPartyCode() + ") under employee " + newDirectEmp.getEmployeeCode()
                            + " (" + newDirectEmp.getEmployeeRole().getDisplayName() + ", downlines preserved=" + downlineCount + ")"
                            + (reason != null && !reason.isBlank() ? " - Reason: " + reason.trim() : ""),
                    null, null, "SUCCESS"
            );
        } else if (newEffectiveEmpId != null && !newEffectiveEmpId.equals(prevEffectiveEmpId) && employeeRepository != null) {
            employeeRepository.findById(newEffectiveEmpId).ifPresent(inheritedEmp ->
                    employeeAuditService.log(
                            inheritedEmp, "ADMIN", actorId, actorUsername,
                            "USER_INHERITED_BY_EMPLOYEE", targetUser.getId(), inheritedEmp.getId(),
                            "Admin mapped " + sourceRole.name() + " " + targetUser.getUsername()
                                    + " into partner downline under employee " + inheritedEmp.getEmployeeCode(),
                            null, null, "SUCCESS"
                    )
            );
        }
    }

    private Map<UUID, Employee> loadEmployeeCacheForUsers(List<User> users) {
        if (employeeRepository == null || users == null || users.isEmpty()) {
            return Collections.emptyMap();
        }
        Set<UUID> empIds = users.stream()
                .map(User::getOnboardedByEmployeeId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
        if (empIds.isEmpty()) {
            return Collections.emptyMap();
        }
        return employeeRepository.findAllById(empIds).stream()
                .collect(Collectors.toMap(Employee::getId, e -> e));
    }

    private Map<UUID, List<User>> loadDirectChildrenMap(List<User> parents, RoleName parentRole) {
        if (parents == null || parents.isEmpty() || parentRole == RoleName.RETAILER) {
            return Collections.emptyMap();
        }
        List<UUID> parentIds = parents.stream().map(User::getId).filter(Objects::nonNull).toList();
        if (parentIds.isEmpty()) {
            return Collections.emptyMap();
        }
        List<User> level1 = userRepository.findByParentUserIdInWithParentAndRoles(parentIds);
        if (level1 == null || level1.isEmpty()) {
            return Collections.emptyMap();
        }
        Map<UUID, List<User>> result = new HashMap<>();
        List<UUID> distIds = new ArrayList<>();
        Map<UUID, UUID> distToRoot = new HashMap<>();
        for (User c : level1) {
            if (c == null || c.getParentUser() == null || c.getParentUser().getId() == null) continue;
            UUID rootId = c.getParentUser().getId();
            result.computeIfAbsent(rootId, k -> new ArrayList<>()).add(c);
            if (hasRole(c, RoleName.DISTRIBUTOR)) {
                distIds.add(c.getId());
                distToRoot.put(c.getId(), rootId);
            }
        }
        if (parentRole == RoleName.SUPER_DISTRIBUTOR && !distIds.isEmpty()) {
            List<User> level2 = userRepository.findByParentUserIdInWithParentAndRoles(distIds);
            if (level2 != null) {
                for (User gc : level2) {
                    if (gc == null || gc.getParentUser() == null || gc.getParentUser().getId() == null) continue;
                    UUID rootId = distToRoot.get(gc.getParentUser().getId());
                    if (rootId != null) {
                        result.computeIfAbsent(rootId, k -> new ArrayList<>()).add(gc);
                    }
                }
            }
        }
        return result;
    }

    private boolean isAncestorOf(User user, UUID targetId) {
        if (user == null || targetId == null) return false;
        Set<UUID> visited = new HashSet<>();
        User current = user;
        while (current != null) {
            if (targetId.equals(current.getId())) {
                return true;
            }
            if (!visited.add(current.getId())) {
                break;
            }
            current = current.getParentUser();
        }
        return false;
    }

    private User resolveAdminUser(JwtPrincipal principal) {
        if (principal != null && principal.username() != null) {
            Optional<User> found = userRepository.findByUsername(principal.username());
            if (found.isPresent()) return found.get();
        }
        return userRepository.findByUsername("admin").orElse(null);
    }

    private String sanitizeQuery(String query) {
        if (query == null) return "";
        String trimmed = query.trim();
        if (trimmed.startsWith("+91")) {
            trimmed = trimmed.substring(3).trim();
        } else if (trimmed.startsWith("91") && trimmed.length() == 12) {
            trimmed = trimmed.substring(2).trim();
        }
        return trimmed;
    }

    private String formatAddress(User u) {
        List<String> parts = new ArrayList<>();
        if (u.getShopAddress() != null && !u.getShopAddress().isBlank()) {
            parts.add(u.getShopAddress().trim());
        } else if (u.getAddressLine1() != null && !u.getAddressLine1().isBlank()) {
            parts.add(u.getAddressLine1().trim());
        }
        if (u.getCity() != null && !u.getCity().isBlank()) {
            parts.add(u.getCity().trim());
        }
        if (u.getStateName() != null && !u.getStateName().isBlank()) {
            parts.add(u.getStateName().trim());
        }
        if (u.getPincode() != null && !u.getPincode().isBlank()) {
            parts.add(u.getPincode().trim());
        }
        return parts.isEmpty() ? "Address not available" : String.join(", ", parts);
    }

    private String formatLocationSummary(User u) {
        List<String> parts = new ArrayList<>();
        String city = firstNonBlank(u.getCity(), u.getShopCity(), u.getShopDistrict());
        String state = firstNonBlank(u.getStateName(), u.getShopState(), u.getPermState());
        String zone = u.getZoneName();
        if (city != null) parts.add(city);
        if (state != null) parts.add(state);
        if (zone != null) parts.add(zone);
        return parts.isEmpty() ? "Location not configured" : String.join(", ", parts);
    }

    private String buildTerritoryMismatchMessage(User user, Employee emp) {
        String loc = formatLocationSummary(user);
        String empRoleDisp = emp.getEmployeeRole() != null ? emp.getEmployeeRole().getDisplayName() : "Employee";
        String territory = emp.getTerritoryLabel() != null && !emp.getTerritoryLabel().isBlank()
                ? emp.getTerritoryLabel()
                : "Unassigned";
        if ("Location not configured".equals(loc)) {
            return "User has no state/city/zone configured, which is required for " + empRoleDisp
                    + " (" + territory + "). Update user location or map under a National Head.";
        }
        return "User location (" + loc + ") is outside " + emp.getFullName() + "'s assigned "
                + empRoleDisp + " territory (" + territory + ").";
    }

    private String resolveOwnerName(User u, Map<UUID, Employee> empCache) {
        if (u.getParentUser() != null) {
            return u.getParentUser().getFullName();
        }
        if (u.getOnboardedByEmployeeId() != null) {
            Employee emp = empCache.get(u.getOnboardedByEmployeeId());
            if (emp != null) return emp.getFullName();
        }
        if (u.getAddedByName() != null && !u.getAddedByName().isBlank()) {
            return u.getAddedByName();
        }
        return "Admin / Self / Direct";
    }

    private String resolveOwnerPartyCode(User u, Map<UUID, Employee> empCache) {
        if (u.getParentUser() != null) {
            return u.getParentUser().getPartyCode() != null ? u.getParentUser().getPartyCode() : "—";
        }
        if (u.getOnboardedByEmployeeId() != null) {
            Employee emp = empCache.get(u.getOnboardedByEmployeeId());
            if (emp != null) return emp.getEmployeeCode();
            if (u.getOnboardedByEmployeeCode() != null) return u.getOnboardedByEmployeeCode();
        }
        if (u.getAddedByPartyCode() != null && !u.getAddedByPartyCode().isBlank()) {
            return u.getAddedByPartyCode();
        }
        return "—";
    }

    private String resolveOwnerRole(User u, Map<UUID, Employee> empCache) {
        if (u.getParentUser() != null) {
            return resolvePrimaryPartnerRole(u.getParentUser());
        }
        if (u.getOnboardedByEmployeeId() != null) {
            return "EMPLOYEE";
        }
        if (u.getAddedByRole() != null && !u.getAddedByRole().isBlank()) {
            return normalizeDisplayOwnerRole(u.getAddedByRole());
        }
        return "ADMIN";
    }

    private String normalizeDisplayOwnerRole(String raw) {
        if (raw == null || raw.isBlank()) return "ADMIN";
        String upper = raw.trim().toUpperCase(Locale.ROOT);
        if (Set.of("NATIONAL_HEADER", "STATE_HEADER", "REGIONAL_HEADER", "EMPLOYEE").contains(upper)) {
            return "EMPLOYEE";
        }
        return upper;
    }

    private String formatEmployeeSubRole(String raw) {
        if (raw == null || raw.isBlank()) return null;
        return switch (raw.trim().toUpperCase(Locale.ROOT)) {
            case "NATIONAL_HEADER" -> "National Head";
            case "STATE_HEADER" -> "State Head";
            case "REGIONAL_HEADER" -> "Zonal Head";
            default -> raw;
        };
    }

    private String formatRoleDisplay(RoleName roleName) {
        return switch (roleName) {
            case RETAILER -> "Retailer";
            case DISTRIBUTOR -> "Distributor";
            case SUPER_DISTRIBUTOR -> "Super Distributor";
            case ADMIN -> "Admin";
        };
    }

    private String firstNonBlank(String... values) {
        for (String v : values) {
            if (v != null && !v.isBlank()) return v.trim();
        }
        return null;
    }

    private UserMappingSearchDto toSearchDto(
            User u,
            String role,
            Map<UUID, Employee> empCache,
            Map<UUID, List<User>> childrenByParent
    ) {
        Employee emp = u.getOnboardedByEmployeeId() != null ? empCache.get(u.getOnboardedByEmployeeId()) : null;
        String ownerRole = resolveOwnerRole(u, empCache);
        String ownerSubRole = u.getParentUser() == null && emp != null && emp.getEmployeeRole() != null
                ? emp.getEmployeeRole().getDisplayName() : null;
        String ownerTerritory = u.getParentUser() == null && emp != null ? emp.getTerritoryLabel() : null;
        UUID ownerId = u.getParentUser() != null
                ? u.getParentUser().getId()
                : (u.getOnboardedByEmployeeId() != null ? u.getOnboardedByEmployeeId() : null);

        List<User> directChildren = childrenByParent.getOrDefault(u.getId(), Collections.emptyList());
        long directDistCount = directChildren.stream().filter(c -> hasRole(c, RoleName.DISTRIBUTOR)).count();
        long directRetCount = directChildren.stream().filter(c -> hasRole(c, RoleName.RETAILER)).count();

        return UserMappingSearchDto.builder()
                .id(u.getId())
                .username(u.getUsername())
                .fullName(u.getFullName())
                .mobile(u.getMobile())
                .partyCode(u.getPartyCode())
                .address(formatAddress(u))
                .stateName(firstNonBlank(u.getStateName(), u.getShopState(), u.getPermState()))
                .city(firstNonBlank(u.getCity(), u.getShopCity(), u.getShopDistrict()))
                .zoneName(u.getZoneName())
                .currentOwnerId(ownerId)
                .currentOwnerName(resolveOwnerName(u, empCache))
                .currentOwnerPartyCode(resolveOwnerPartyCode(u, empCache))
                .currentOwnerRole(ownerRole)
                .currentOwnerSubRole(ownerSubRole)
                .currentOwnerTerritory(ownerTerritory)
                .assignedEmployeeId(u.getOnboardedByEmployeeId())
                .assignedEmployeeName(emp != null ? emp.getFullName() : null)
                .assignedEmployeeCode(emp != null ? emp.getEmployeeCode() : u.getOnboardedByEmployeeCode())
                .assignedEmployeeRole(emp != null && emp.getEmployeeRole() != null ? emp.getEmployeeRole().getDisplayName() : null)
                .downlineDistributorCount(directDistCount)
                .downlineRetailerCount(directRetCount)
                .status(u.getStatus() != null ? u.getStatus().name() : "ACTIVE")
                .role(role)
                .build();
    }
}
