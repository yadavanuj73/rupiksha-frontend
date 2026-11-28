package com.rupiksha.backend.repository;

import com.rupiksha.backend.domain.Recharge;
import com.rupiksha.backend.domain.TransactionStatus;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public interface RechargeRepository extends JpaRepository<Recharge, UUID> {
    Optional<Recharge> findByMerchantRefNo(String merchantRefNo);

    @Query("SELECT r FROM Recharge r WHERE (:userId IS NULL OR r.user.id = :userId) " +
           "AND (cast(:status as string) IS NULL OR r.status = :status) " +
           "AND (cast(:startDate as timestamp) IS NULL OR r.createdAt >= :startDate) " +
           "AND (cast(:endDate as timestamp) IS NULL OR r.createdAt <= :endDate) " +
           "AND (cast(:search as string) IS NULL OR " +
           "lower(r.merchantRefNo) LIKE concat('%', lower(cast(:search as string)), '%') OR " +
           "lower(r.mobileNo) LIKE concat('%', lower(cast(:search as string)), '%') OR " +
           "(r.operatorTxnId IS NOT NULL AND lower(r.operatorTxnId) LIKE concat('%', lower(cast(:search as string)), '%')) OR " +
           "lower(r.user.mobile) LIKE concat('%', lower(cast(:search as string)), '%') OR " +
           "(r.user.partyCode IS NOT NULL AND lower(r.user.partyCode) LIKE concat('%', lower(cast(:search as string)), '%')) OR " +
           "lower(r.user.username) LIKE concat('%', lower(cast(:search as string)), '%') OR " +
           "lower(r.user.fullName) LIKE concat('%', lower(cast(:search as string)), '%'))")
    Page<Recharge> findForAdmin(
            @Param("userId") UUID userId,
            @Param("status") TransactionStatus status,
            @Param("startDate") Instant startDate,
            @Param("endDate") Instant endDate,
            @Param("search") String search,
            Pageable pageable);

    @Query("SELECT r FROM Recharge r WHERE (:userId IS NULL OR r.user.id = :userId) " +
           "AND (cast(:status as string) IS NULL OR r.status = :status) " +
           "AND (cast(:startDate as timestamp) IS NULL OR r.createdAt >= :startDate) " +
           "AND (cast(:endDate as timestamp) IS NULL OR r.createdAt <= :endDate) " +
           "AND (cast(:search as string) IS NULL OR " +
           "lower(r.merchantRefNo) LIKE concat('%', lower(cast(:search as string)), '%') OR " +
           "lower(r.mobileNo) LIKE concat('%', lower(cast(:search as string)), '%') OR " +
           "(r.operatorTxnId IS NOT NULL AND lower(r.operatorTxnId) LIKE concat('%', lower(cast(:search as string)), '%')) OR " +
           "lower(r.user.mobile) LIKE concat('%', lower(cast(:search as string)), '%') OR " +
           "(r.user.partyCode IS NOT NULL AND lower(r.user.partyCode) LIKE concat('%', lower(cast(:search as string)), '%')) OR " +
           "lower(r.user.username) LIKE concat('%', lower(cast(:search as string)), '%') OR " +
           "lower(r.user.fullName) LIKE concat('%', lower(cast(:search as string)), '%'))")
    List<Recharge> findAllForAdmin(
            @Param("userId") UUID userId,
            @Param("status") TransactionStatus status,
            @Param("startDate") Instant startDate,
            @Param("endDate") Instant endDate,
            @Param("search") String search,
            Sort sort);

    @Query("SELECT r FROM Recharge r JOIN FETCH r.user WHERE r.user.id IN :userIds")
    List<Recharge> findForScopedUsers(@Param("userIds") Collection<UUID> userIds);

    @Query("SELECT r FROM Recharge r JOIN FETCH r.user WHERE r.user.id IN :userIds " +
           "AND r.createdAt >= :startDate AND r.createdAt <= :endDate")
    List<Recharge> findForScopedUsersBetween(
            @Param("userIds") Collection<UUID> userIds,
            @Param("startDate") Instant startDate,
            @Param("endDate") Instant endDate);
}
