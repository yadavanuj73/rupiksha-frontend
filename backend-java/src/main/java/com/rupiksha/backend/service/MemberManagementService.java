package com.rupiksha.backend.service;

import com.rupiksha.backend.api.dto.*;
import com.rupiksha.backend.domain.*;
import com.rupiksha.backend.repository.*;
import com.rupiksha.backend.security.JwtPrincipal;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.*;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.*;
import java.util.stream.Collectors;

@Slf4j
@Service
@RequiredArgsConstructor
public class MemberManagementService {

    private final UserRepository userRepository;
    private final UserServiceRepository userServiceRepository;
    private final WalletRepository walletRepository;
    private final TxnRepository txnRepository;
    private final HierarchyService hierarchyService;
    private final AdminWalletActionPinService adminWalletActionPinService;
    private final AdminWalletPinAuditLogRepository adminWalletPinAuditLogRepository;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private com.rupiksha.backend.repository.PgWalletRepository pgWalletRepository;

    public Page<MemberDetailResponse> getAllMembers(Pageable pageable, String search) {
        return getAllMembers(pageable, search, null);
    }

    public Page<MemberDetailResponse> getAllMembers(Pageable pageable, String search, JwtPrincipal principal) {
        Page<User> users;
        boolean isAdmin = hierarchyService.isAdmin(principal);
        if (isAdmin || principal == null) {
            if (search != null && !search.isEmpty()) {
                users = userRepository.findBySearch(search, pageable);
            } else {
                users = userRepository.findAll(pageable);
            }
        } else {
            Set<UUID> downlineIds = hierarchyService.getDownlineUserIds(UUID.fromString(principal.userId()));
            if (downlineIds.isEmpty()) {
                return Page.empty(pageable);
            }
            if (search != null && !search.isEmpty()) {
                users = userRepository.findByIdInAndSearch(downlineIds, search, pageable);
            } else {
                users = userRepository.findByIdIn(downlineIds, pageable);
            }
        }

        // Batch-load wallets & PG wallets for all users on this page in ONE query each (eliminates N+1).
        List<UUID> userIds = users.stream().map(User::getId).collect(Collectors.toList());
        Map<UUID, BigDecimal> walletBalanceMap = walletRepository.findByUserIdIn(userIds)
                .stream()
                .collect(Collectors.toMap(
                        w -> w.getUser().getId(),
                        Wallet::getBalance,
                        (a, b) -> a  // keep first on duplicate
                ));
        Map<UUID, BigDecimal> pgWalletBalanceMap = pgWalletRepository == null || userIds.isEmpty()
                ? Collections.emptyMap()
                : pgWalletRepository.findByUserIdIn(userIds)
                        .stream()
                        .filter(w -> w != null && w.getUser() != null && w.getUser().getId() != null)
                        .collect(Collectors.toMap(
                                w -> w.getUser().getId(),
                                w -> w.getBalance() != null ? w.getBalance() : BigDecimal.ZERO,
                                (a, b) -> a
                        ));

        return users.map(user -> mapToMemberDetail(user, walletBalanceMap, pgWalletBalanceMap, false));
    }

    public MemberDetailResponse getMemberDetail(UUID userId, boolean includePassword) {
        return getMemberDetail(userId, includePassword, null);
    }

    public MemberDetailResponse getMemberDetail(UUID userId, boolean includePassword, JwtPrincipal principal) {
        if (principal != null && !hierarchyService.isAdmin(principal)) {
            hierarchyService.validateHierarchyAccess(principal, userId);
        }
        User user = userRepository.findById(userId)
                .orElseThrow(() -> new RuntimeException("User not found"));
        return mapToMemberDetail(user, Collections.emptyMap(), false);
    }

    @Transactional
    public UserServiceDTO toggleUserService(UUID userId, ServiceToggleRequest request, JwtPrincipal admin) {
        return toggleUserService(
                userId,
                request,
                admin,
                request != null ? request.getPin() : null,
                null,
                null,
                null
        );
    }

    @Transactional
    public UserServiceDTO toggleUserService(
            UUID userId,
            ServiceToggleRequest request,
            JwtPrincipal admin,
            String submittedPin,
            String clientIp,
            String userAgent,
            String correlationId
    ) {
        // 1. Enforce authenticated ADMIN authority in both JWT principal and database
        User adminUser = resolveAndEnforceAdmin(admin);

        // 2. Validate requested parameters strictly
        if (userId == null) {
            throw new IllegalArgumentException("Target user ID is required");
        }
        if (request == null || request.getServiceType() == null || request.getEnable() == null) {
            throw new IllegalArgumentException("serviceType and enable boolean are required");
        }
        if (request.getUserId() != null && !request.getUserId().equals(userId)) {
            throw new IllegalArgumentException("Target user ID mismatch");
        }

        User targetUser = userRepository.findById(userId)
                .orElseThrow(() -> new IllegalArgumentException("User not found"));

        boolean requestedEnable = Boolean.TRUE.equals(request.getEnable());
        AdminWalletOperationType operationType = requestedEnable
                ? AdminWalletOperationType.ENABLE_USER_SERVICE
                : AdminWalletOperationType.DISABLE_USER_SERVICE;

        boolean hasClientCorrelationId = correlationId != null && !correlationId.isBlank();
        String effectiveCorrelationId = hasClientCorrelationId ? correlationId.trim() : UUID.randomUUID().toString();
        String newStatusLabel = requestedEnable ? "ENABLED" : "DISABLED";
        String sanitizedRemarks = sanitizeRemarks(request.getRemarks());

        String preVerificationMetadata = buildServiceAuditMetadata(
                request.getServiceType(), null, newStatusLabel, sanitizedRemarks
        );

        // 3. Centralized server-side 6-digit Admin PIN verification BEFORE reading/mutating service state
        adminWalletActionPinService.verifyActionPin(
                adminUser.getId(),
                adminUser.getUsername(),
                operationType,
                targetUser.getId(),
                targetUser.getUsername(),
                BigDecimal.ZERO,
                null,
                submittedPin,
                clientIp,
                userAgent,
                effectiveCorrelationId,
                preVerificationMetadata
        );

        // 4. Perform atomic state validation and update under pessimistic lock
        String refId = "SRV-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase(Locale.ROOT);
        try {
            if (hasClientCorrelationId && adminWalletPinAuditLogRepository.existsByCorrelationIdAndOutcome(
                    effectiveCorrelationId, AdminWalletPinAuditOutcome.OPERATION_COMPLETED)) {
                throw new IllegalStateException("Duplicate or replayed service update request rejected.");
            }

            Optional<UserService> existingService = userServiceRepository
                    .findByUserIdAndServiceTypeForUpdate(userId, request.getServiceType());

            String previousStatusLabel;
            UserService userService;
            if (existingService.isPresent()) {
                userService = existingService.get();
                if (userService.getUser() == null || !targetUser.getId().equals(userService.getUser().getId())) {
                    throw new IllegalStateException("Requested service record does not belong to target user.");
                }
                if (Objects.equals(userService.getIsEnabled(), requestedEnable)) {
                    throw new IllegalStateException("Service " + request.getServiceType().name()
                            + " is already " + (requestedEnable ? "enabled" : "disabled") + " for this user.");
                }

                previousStatusLabel = Boolean.TRUE.equals(userService.getIsEnabled()) ? "ENABLED" : "DISABLED";
                userService.setIsEnabled(requestedEnable);
                if (requestedEnable) {
                    userService.setEnabledBy(adminUser.getUsername());
                    userService.setEnabledAt(Instant.now());
                    userService.setDisabledBy(null);
                    userService.setDisabledAt(null);
                } else {
                    userService.setDisabledBy(adminUser.getUsername());
                    userService.setDisabledAt(Instant.now());
                }
            } else {
                previousStatusLabel = "UNINITIALIZED";
                userService = new UserService();
                userService.setUser(targetUser);
                userService.setServiceType(request.getServiceType());
                userService.setIsEnabled(requestedEnable);
                userService.setEnabledBy(adminUser.getUsername());
                userService.setEnabledAt(Instant.now());
                if (!requestedEnable) {
                    userService.setDisabledBy(adminUser.getUsername());
                    userService.setDisabledAt(Instant.now());
                }
            }

            userService.setRemarks(request.getRemarks());
            UserService saved = userServiceRepository.saveAndFlush(userService);

            String completionMetadata = buildServiceAuditMetadata(
                    request.getServiceType(), previousStatusLabel, newStatusLabel, sanitizedRemarks
            );

            adminWalletActionPinService.recordOperationSuccess(
                    adminUser.getId(),
                    adminUser.getUsername(),
                    operationType,
                    targetUser.getId(),
                    targetUser.getUsername(),
                    BigDecimal.ZERO,
                    null,
                    refId,
                    clientIp,
                    effectiveCorrelationId,
                    completionMetadata
            );

            log.info("[SERVICE_AUDIT] Admin {} {} service {} for user {} ({} -> {}), ref={}",
                    adminUser.getUsername(),
                    requestedEnable ? "ENABLED" : "DISABLED",
                    request.getServiceType().name(),
                    targetUser.getUsername(),
                    previousStatusLabel,
                    newStatusLabel,
                    refId);

            return mapToUserServiceDTO(saved);
        } catch (Exception ex) {
            adminWalletActionPinService.recordOperationFailure(
                    adminUser.getId(),
                    adminUser.getUsername(),
                    operationType,
                    targetUser.getId(),
                    targetUser.getUsername(),
                    BigDecimal.ZERO,
                    null,
                    request.getServiceType().name() + ": " + ex.getMessage(),
                    clientIp,
                    effectiveCorrelationId
            );
            throw ex;
        }
    }

    private User resolveAndEnforceAdmin(JwtPrincipal principal) {
        if (principal == null || principal.userId() == null || principal.userId().isBlank()) {
            throw new AccessDeniedException("Authentication required");
        }
        boolean hasAdminClaim = principal.roles() != null && principal.roles().stream()
                .anyMatch(r -> "ADMIN".equalsIgnoreCase(r) || "ROLE_ADMIN".equalsIgnoreCase(r));
        if (!hasAdminClaim) {
            throw new AccessDeniedException("Access denied: only administrators can manage user services");
        }
        UUID adminId;
        try {
            adminId = UUID.fromString(principal.userId().trim());
        } catch (IllegalArgumentException e) {
            throw new AccessDeniedException("Invalid administrator identifier");
        }
        User adminUser = userRepository.findById(adminId)
                .orElseThrow(() -> new AccessDeniedException("Administrator account not found"));
        boolean hasDbAdminRole = adminUser.getRoles() != null && adminUser.getRoles().stream()
                .anyMatch(r -> r.getName() == RoleName.ADMIN);
        if (!hasDbAdminRole) {
            throw new AccessDeniedException("Access denied: administrator role required");
        }
        if (adminUser.getStatus() == UserStatus.INACTIVE || adminUser.getStatus() == UserStatus.REJECTED) {
            throw new AccessDeniedException("Access denied: administrator account is inactive");
        }
        return adminUser;
    }

    private String sanitizeRemarks(String raw) {
        if (raw == null) return "";
        String cleaned = raw.replaceAll("[\\r\\n]+", " ").trim();
        return cleaned.length() > 250 ? cleaned.substring(0, 250) : cleaned;
    }

    private String buildServiceAuditMetadata(
            ServiceType serviceType,
            String previousStatus,
            String newStatus,
            String remarks
    ) {
        StringBuilder sb = new StringBuilder();
        sb.append("serviceType=").append(serviceType != null ? serviceType.name() : "UNKNOWN");
        if (previousStatus != null) {
            sb.append(",previousStatus=").append(previousStatus);
        }
        if (newStatus != null) {
            sb.append(",newStatus=").append(newStatus);
        }
        if (remarks != null && !remarks.isBlank()) {
            sb.append(",remarks=").append(remarks);
        }
        return sb.toString();
    }

    public List<UserServiceDTO> getUserServices(UUID userId) {
        return getUserServices(userId, null);
    }

    public List<UserServiceDTO> getUserServices(UUID userId, JwtPrincipal principal) {
        if (principal != null && !hierarchyService.isAdmin(principal)) {
            hierarchyService.validateHierarchyAccess(principal, userId);
        }
        List<UserService> services = userServiceRepository.findByUserId(userId);
        if (services.isEmpty()) {
            // Initialize default services for user
            return initializeDefaultServices(userId);
        }
        return services.stream()
                .map(this::mapToUserServiceDTO)
                .collect(Collectors.toList());
    }

    @Transactional
    public List<UserServiceDTO> initializeDefaultServices(UUID userId) {
        User user = userRepository.findById(userId)
                .orElseThrow(() -> new RuntimeException("User not found"));

        List<UserService> existing = userServiceRepository.findByUserId(userId);
        if (!existing.isEmpty()) {
            return existing.stream()
                    .map(this::mapToUserServiceDTO)
                    .collect(Collectors.toList());
        }

        List<UserService> services = new ArrayList<>();
        for (ServiceType type : ServiceType.values()) {
            boolean defaultEnable = switch (type) {
                case AEPS, BBPS, PAYOUT, DMT -> false;
                default -> true;
            };
            UserService service = new UserService();
            service.setUser(user);
            service.setServiceType(type);
            service.setIsEnabled(defaultEnable);
            service.setEnabledBy("system");
            service.setEnabledAt(Instant.now());
            services.add(userServiceRepository.save(service));
        }
        
        return services.stream()
                .map(this::mapToUserServiceDTO)
                .collect(Collectors.toList());
    }

    private MemberDetailResponse mapToMemberDetail(User user) {
        return mapToMemberDetail(user, Collections.emptyMap(), false);
    }

    /**
     * Maps a User to MemberDetailResponse using a pre-fetched wallet balance map.
     * When the map is empty (e.g. single-user getMemberDetail), falls back to a direct
     * wallet lookup — one query is acceptable for a single-user detail view.
     */
    private MemberDetailResponse mapToMemberDetail(User user, Map<UUID, BigDecimal> walletBalanceMap, boolean includePassword) {
        return mapToMemberDetail(user, walletBalanceMap, null, includePassword);
    }

    private MemberDetailResponse mapToMemberDetail(
            User user,
            Map<UUID, BigDecimal> walletBalanceMap,
            Map<UUID, BigDecimal> pgWalletBalanceMap,
            boolean includePassword) {
        BigDecimal balance;
        if (walletBalanceMap.containsKey(user.getId())) {
            balance = walletBalanceMap.get(user.getId());
        } else {
            // Fallback for single-user detail view (getMemberDetail)
            balance = walletRepository.findByUserId(user.getId())
                    .map(Wallet::getBalance)
                    .orElse(BigDecimal.ZERO);
        }
        BigDecimal pgBalance;
        if (pgWalletBalanceMap != null) {
            pgBalance = pgWalletBalanceMap.getOrDefault(user.getId(), BigDecimal.ZERO);
        } else if (pgWalletRepository != null) {
            pgBalance = pgWalletRepository.findByUserId(user.getId())
                    .map(PgWallet::getBalance)
                    .orElse(BigDecimal.ZERO);
        } else {
            pgBalance = BigDecimal.ZERO;
        }
        
        // Get last AEPS transaction
        Optional<Txn> lastAepsTxn = txnRepository.findTopByUserIdAndServiceTypeOrderByCreatedAtDesc(
                user.getId(), "AEPS");
            
            // Get total AEPS transaction count
            Integer aepsCount = txnRepository.countByUserIdAndServiceType(user.getId(), "AEPS");
        
        List<UserServiceDTO> services = getUserServices(user.getId());

        String addedByName = user.getAddedByName();
        String addedByPartyCode = user.getAddedByPartyCode();
        String addedByRole = user.getAddedByRole();
        String addedByUserRef = user.getAddedByUserRef();

        if (user.getParentUser() != null) {
            addedByName = user.getParentUser().getFullName();
            addedByPartyCode = user.getParentUser().getPartyCode();
            addedByUserRef = user.getParentUser().getId().toString();
            addedByRole = user.getParentUser().getRoles().stream()
                    .map(r -> r.getName().name())
                    .findFirst()
                    .orElse("DISTRIBUTOR");
        }

        MemberDetailResponse.MemberDetailResponseBuilder builder = MemberDetailResponse.builder()
                .id(user.getId())
                .username(user.getUsername())
                .mobile(user.getMobile())
                .email(user.getEmail())
                .fullName(user.getFullName())
                .status(user.getStatus())
                .kycStatus(user.getKycStatus())
                .aadhaarNumber(user.getAadhaarNumber())
                .panNumber(user.getPanNumber())
                .photoUrl(user.getPhotoUrl())
                .aadhaarPhotoUrl(user.getAadhaarPhotoUrl())
                .panPhotoUrl(user.getPanPhotoUrl())
                .addressLine1(user.getAddressLine1())
                .city(user.getCity())
                .stateName(user.getStateName())
                .pincode(user.getPincode())
                .businessName(user.getBusinessName())
                .partyCode(user.getPartyCode())
                .addedByUserRef(addedByUserRef)
                .addedByName(addedByName)
                .addedByRole(addedByRole)
                .addedByPartyCode(addedByPartyCode)
                .kycRejectionReason(user.getKycRejectionReason())
                .kycSubmittedAt(user.getKycSubmittedAt())
                .kycApprovedAt(user.getKycApprovedAt())
                .roles(user.getRoles().stream().map(Role::getName).collect(Collectors.toSet()))
                .walletBalance(balance)
                .pgWalletBalance(pgBalance)
                .services(services)
                .createdAt(user.getCreatedAt())
                .updatedAt(user.getUpdatedAt())
                .totalAepsTxnCount(aepsCount);

        if (lastAepsTxn.isPresent()) {
            builder.lastAepsTxnDate(lastAepsTxn.get().getCreatedAt().toString());
        }

        // Security fix: Never expose password hashes under any condition
        builder.password(null);

        return builder.build();
    }

    private UserServiceDTO mapToUserServiceDTO(UserService service) {
        return UserServiceDTO.builder()
                .id(service.getId())
                .serviceType(service.getServiceType())
                .isEnabled(service.getIsEnabled())
                .enabledBy(service.getEnabledBy())
                .enabledAt(service.getEnabledAt())
                .disabledBy(service.getDisabledBy())
                .disabledAt(service.getDisabledAt())
                .remarks(service.getRemarks())
                .build();
    }
}
