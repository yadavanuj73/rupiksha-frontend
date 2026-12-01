package com.rupiksha.backend.repository;

import com.rupiksha.backend.domain.User;
import com.rupiksha.backend.domain.KycStatus;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import com.rupiksha.backend.domain.RoleName;

public interface UserRepository extends JpaRepository<User, UUID> {
    Optional<User> findByUsername(String username);

    @Query(value = "SELECT * FROM users u WHERE u.email = :email ORDER BY u.created_at ASC LIMIT 1", nativeQuery = true)
    Optional<User> findByEmail(@Param("email") String email);

    @Query(value = "SELECT * FROM users u WHERE u.mobile = :mobile ORDER BY u.created_at ASC LIMIT 1", nativeQuery = true)
    Optional<User> findByMobile(@Param("mobile") String mobile);

    @Query(value = "SELECT * FROM users u WHERE u.mobile = :mobile OR u.mobile = CONCAT('91', :mobile) OR u.mobile = CONCAT('+91', :mobile) OR RIGHT(u.mobile, 10) = :mobile ORDER BY u.created_at ASC", nativeQuery = true)
    List<User> findAllByMobile(@Param("mobile") String mobile);

    @Query(value = "SELECT * FROM users u WHERE (u.mobile LIKE CONCAT(:prefix, '%') OR u.mobile LIKE CONCAT('91', :prefix, '%') OR u.mobile LIKE CONCAT('+91', :prefix, '%')) ORDER BY u.created_at ASC LIMIT 10", nativeQuery = true)
    List<User> findByMobilePrefix(@Param("prefix") String prefix);

    Optional<User> findByPartyCode(String partyCode);
    boolean existsByPartyCode(String partyCode);
    Optional<User> findByCmsMerchantId(String cmsMerchantId);
    Optional<User> findByUpicwMerchantId(String upicwMerchantId);
    Optional<User> findByAepsMerchantId(String aepsMerchantId);
    Optional<User> findByAepsAgentId(String aepsAgentId);
    List<User> findByKycStatus(KycStatus kycStatus);

    @Query("SELECT u FROM User u JOIN u.roles r WHERE u.mobile = :mobile AND r.name = :role")
    Optional<User> findByMobileAndRole(@Param("mobile") String mobile, @Param("role") RoleName role);

    @Query("SELECT u FROM User u JOIN u.roles r WHERE u.mobile = :mobile AND r.name = :role")
    List<User> findAllByMobileAndRole(@Param("mobile") String mobile, @Param("role") RoleName role);

    @Query("SELECT u FROM User u JOIN u.roles r WHERE u.email = :email AND r.name = :role")
    Optional<User> findByEmailAndRole(@Param("email") String email, @Param("role") RoleName role);

    @Query("SELECT u FROM User u JOIN u.roles r WHERE u.username = :username AND r.name = :role")
    Optional<User> findByUsernameAndRole(@Param("username") String username, @Param("role") RoleName role);
    
    @Query("SELECT u FROM User u WHERE " +
           "LOWER(u.username) LIKE CONCAT('%', LOWER(:search), '%') OR " +
           "LOWER(u.fullName) LIKE CONCAT('%', LOWER(:search), '%') OR " +
           "LOWER(u.mobile) LIKE CONCAT('%', LOWER(:search), '%') OR " +
           "LOWER(u.email) LIKE CONCAT('%', LOWER(:search), '%')")
    Page<User> findBySearch(@Param("search") String search, Pageable pageable);

    @Query("SELECT u.id FROM User u WHERE " +
           "LOWER(u.username) LIKE CONCAT('%', LOWER(:search), '%') OR " +
           "LOWER(u.fullName) LIKE CONCAT('%', LOWER(:search), '%') OR " +
           "LOWER(u.mobile) LIKE CONCAT('%', LOWER(:search), '%') OR " +
           "(u.partyCode IS NOT NULL AND LOWER(u.partyCode) LIKE CONCAT('%', LOWER(:search), '%'))")
    List<UUID> findUserIdsBySearchTerm(@Param("search") String search);

    @Query("SELECT u FROM User u JOIN u.roles r WHERE r.name = :role AND (" +
           ":search IS NULL OR :search = '' OR " +
           "LOWER(u.mobile) LIKE LOWER(CONCAT('%', :search, '%')) OR " +
           "(u.partyCode IS NOT NULL AND LOWER(u.partyCode) LIKE LOWER(CONCAT('%', :search, '%'))) OR " +
           "LOWER(u.fullName) LIKE LOWER(CONCAT('%', :search, '%')) OR " +
           "LOWER(u.username) LIKE LOWER(CONCAT('%', :search, '%')) OR " +
           "LOWER(CAST(u.id AS string)) LIKE LOWER(CONCAT('%', :search, '%')))")
    Page<User> findByRoleAndSearch(@Param("role") RoleName role, @Param("search") String search, Pageable pageable);

    @Query("SELECT u FROM User u JOIN u.roles r WHERE r.name = :role AND u.status IN ('ACTIVE', 'APPROVED') AND (" +
           ":search IS NULL OR :search = '' OR " +
           "LOWER(u.mobile) LIKE LOWER(CONCAT('%', :search, '%')) OR " +
           "(u.partyCode IS NOT NULL AND LOWER(u.partyCode) LIKE LOWER(CONCAT('%', :search, '%'))) OR " +
           "LOWER(u.fullName) LIKE LOWER(CONCAT('%', :search, '%')) OR " +
           "LOWER(u.username) LIKE LOWER(CONCAT('%', :search, '%')) OR " +
           "LOWER(CAST(u.id AS string)) LIKE LOWER(CONCAT('%', :search, '%')))")
    Page<User> findEligibleParentsByRoleAndSearch(@Param("role") RoleName role, @Param("search") String search, Pageable pageable);

    @Query("SELECT u FROM User u WHERE u.id IN :ids AND (" +
           ":search IS NULL OR :search = '' OR " +
           "LOWER(u.username) LIKE CONCAT('%', LOWER(:search), '%') OR " +
           "LOWER(u.fullName) LIKE CONCAT('%', LOWER(:search), '%') OR " +
           "LOWER(u.mobile) LIKE CONCAT('%', LOWER(:search), '%') OR " +
           "LOWER(u.email) LIKE CONCAT('%', LOWER(:search), '%') OR " +
           "(u.partyCode IS NOT NULL AND LOWER(u.partyCode) LIKE CONCAT('%', LOWER(:search), '%')))")
    Page<User> findByIdInAndSearch(@Param("ids") java.util.Collection<UUID> ids, @Param("search") String search, Pageable pageable);

    Page<User> findByIdIn(java.util.Collection<UUID> ids, Pageable pageable);

    @Query("SELECT DISTINCT u FROM User u LEFT JOIN FETCH u.parentUser LEFT JOIN FETCH u.roles WHERE u.onboardedByEmployeeId IN :employeeIds")
    List<User> findByOnboardedByEmployeeIdInWithParentAndRoles(@Param("employeeIds") java.util.Collection<UUID> employeeIds);

    @Query("SELECT DISTINCT u FROM User u LEFT JOIN FETCH u.parentUser LEFT JOIN FETCH u.roles WHERE u.parentUser.id IN :parentIds")
    List<User> findByParentUserIdInWithParentAndRoles(@Param("parentIds") java.util.Collection<UUID> parentIds);

    @Query("SELECT DISTINCT u FROM User u LEFT JOIN FETCH u.parentUser LEFT JOIN FETCH u.roles WHERE u.onboardedByEmployeeId IS NOT NULL")
    List<User> findAllByOnboardedByEmployeeIdIsNotNullWithParentAndRoles();
}

