package com.rupiksha.aeps.repository;

import com.rupiksha.aeps.entity.PayoutTransaction;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;
import jakarta.persistence.LockModeType;

import java.time.LocalDateTime;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

@Repository
public interface PayoutTransactionRepository extends JpaRepository<PayoutTransaction, Long> {
    
    Optional<PayoutTransaction> findByOrderId(String orderId);
    
    Optional<PayoutTransaction> findByProviderTxnId(String providerTxnId);

    Optional<PayoutTransaction> findByIdempotencyKey(String idempotencyKey);

    boolean existsByIdempotencyKey(String idempotencyKey);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT t FROM PayoutTransaction t WHERE t.orderId = :orderId")
    Optional<PayoutTransaction> findWithLockByOrderId(@Param("orderId") String orderId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT t FROM PayoutTransaction t WHERE t.providerTxnId = :providerTxnId")
    Optional<PayoutTransaction> findWithLockByProviderTxnId(@Param("providerTxnId") String providerTxnId);

    @Query("SELECT t FROM PayoutTransaction t WHERE t.status IN :statuses " +
           "AND t.createdAt >= :afterDate AND t.createdAt <= :beforeDate " +
           "ORDER BY t.createdAt ASC")
    List<PayoutTransaction> findPendingForReconciliation(
            @Param("statuses") List<String> statuses,
            @Param("afterDate") LocalDateTime afterDate,
            @Param("beforeDate") LocalDateTime beforeDate
    );
    
    List<PayoutTransaction> findByUserId(String userId);
    
    List<PayoutTransaction> findByUserIdAndStatus(String userId, String status);
    
    List<PayoutTransaction> findByUserIdAndCreatedAtBetween(
        String userId, 
        LocalDateTime startDate, 
        LocalDateTime endDate
    );
    
    List<PayoutTransaction> findByStatus(String status);
    
    boolean existsByOrderId(String orderId);

    @Query("SELECT t FROM PayoutTransaction t WHERE t.userId = :userId " +
           "AND (cast(:status as string) IS NULL OR t.status = :status) " +
           "AND (cast(:startDate as timestamp) IS NULL OR t.createdAt >= :startDate) " +
           "AND (cast(:endDate as timestamp) IS NULL OR t.createdAt <= :endDate) " +
           "AND (cast(:search as string) IS NULL OR " +
           "lower(t.orderId) LIKE concat('%', lower(cast(:search as string)), '%') OR " +
           "lower(t.utr) LIKE concat('%', lower(cast(:search as string)), '%') OR " +
           "lower(t.beneficiaryName) LIKE concat('%', lower(cast(:search as string)), '%') OR " +
           "lower(t.accountNumber) LIKE concat('%', lower(cast(:search as string)), '%') OR " +
           "lower(t.mobileNumber) LIKE concat('%', lower(cast(:search as string)), '%'))")
    Page<PayoutTransaction> findWithFilters(
            @Param("userId") String userId,
            @Param("status") String status,
            @Param("startDate") LocalDateTime startDate,
            @Param("endDate") LocalDateTime endDate,
            @Param("search") String search,
            Pageable pageable);

    @Query("SELECT t FROM PayoutTransaction t WHERE t.userId = :userId " +
           "AND (cast(:status as string) IS NULL OR t.status = :status) " +
           "AND (cast(:startDate as timestamp) IS NULL OR t.createdAt >= :startDate) " +
           "AND (cast(:endDate as timestamp) IS NULL OR t.createdAt <= :endDate) " +
           "AND (cast(:search as string) IS NULL OR " +
           "lower(t.orderId) LIKE concat('%', lower(cast(:search as string)), '%') OR " +
           "lower(t.utr) LIKE concat('%', lower(cast(:search as string)), '%') OR " +
           "lower(t.beneficiaryName) LIKE concat('%', lower(cast(:search as string)), '%') OR " +
           "lower(t.accountNumber) LIKE concat('%', lower(cast(:search as string)), '%') OR " +
           "lower(t.mobileNumber) LIKE concat('%', lower(cast(:search as string)), '%'))")
    List<PayoutTransaction> findAllWithFilters(
            @Param("userId") String userId,
            @Param("status") String status,
            @Param("startDate") LocalDateTime startDate,
            @Param("endDate") LocalDateTime endDate,
            @Param("search") String search,
            Sort sort);

    @Query("SELECT COUNT(t), COALESCE(SUM(t.amount), 0) FROM PayoutTransaction t " +
           "WHERE t.createdAt >= :startDate AND t.createdAt <= :endDate AND t.status IN ('SUCCESS', 'PENDING', 'INITIATED')")
    List<Object[]> getAggregatedStats(
            @Param("startDate") LocalDateTime startDate,
            @Param("endDate") LocalDateTime endDate);

    @Query("SELECT t FROM PayoutTransaction t WHERE " +
           "(cast(:status as string) IS NULL OR t.status = :status) " +
           "AND (cast(:startDate as timestamp) IS NULL OR t.createdAt >= :startDate) " +
           "AND (cast(:endDate as timestamp) IS NULL OR t.createdAt <= :endDate) " +
           "AND (cast(:search as string) IS NULL OR " +
           "lower(t.orderId) LIKE concat('%', lower(cast(:search as string)), '%') OR " +
           "lower(t.utr) LIKE concat('%', lower(cast(:search as string)), '%') OR " +
           "lower(t.beneficiaryName) LIKE concat('%', lower(cast(:search as string)), '%') OR " +
           "lower(t.accountNumber) LIKE concat('%', lower(cast(:search as string)), '%') OR " +
           "lower(t.mobileNumber) LIKE concat('%', lower(cast(:search as string)), '%'))")
    Page<PayoutTransaction> findForAdmin(
            @Param("status") String status,
            @Param("startDate") LocalDateTime startDate,
            @Param("endDate") LocalDateTime endDate,
            @Param("search") String search,
            Pageable pageable);

    @Query("SELECT t FROM PayoutTransaction t WHERE " +
           "(cast(:status as string) IS NULL OR t.status = :status) " +
           "AND (cast(:startDate as timestamp) IS NULL OR t.createdAt >= :startDate) " +
           "AND (cast(:endDate as timestamp) IS NULL OR t.createdAt <= :endDate) " +
           "AND (lower(t.orderId) LIKE concat('%', lower(cast(:search as string)), '%') OR " +
           "lower(t.utr) LIKE concat('%', lower(cast(:search as string)), '%') OR " +
           "lower(t.beneficiaryName) LIKE concat('%', lower(cast(:search as string)), '%') OR " +
           "lower(t.accountNumber) LIKE concat('%', lower(cast(:search as string)), '%') OR " +
           "lower(t.mobileNumber) LIKE concat('%', lower(cast(:search as string)), '%') OR " +
           "t.userId IN :matchingUserIds)")
    Page<PayoutTransaction> findForAdminWithUserIds(
            @Param("status") String status,
            @Param("startDate") LocalDateTime startDate,
            @Param("endDate") LocalDateTime endDate,
            @Param("search") String search,
            @Param("matchingUserIds") List<String> matchingUserIds,
            Pageable pageable);

    @Query("SELECT t FROM PayoutTransaction t WHERE " +
           "(cast(:status as string) IS NULL OR t.status = :status) " +
           "AND (cast(:startDate as timestamp) IS NULL OR t.createdAt >= :startDate) " +
           "AND (cast(:endDate as timestamp) IS NULL OR t.createdAt <= :endDate) " +
           "AND (cast(:search as string) IS NULL OR " +
           "lower(t.orderId) LIKE concat('%', lower(cast(:search as string)), '%') OR " +
           "lower(t.utr) LIKE concat('%', lower(cast(:search as string)), '%') OR " +
           "lower(t.beneficiaryName) LIKE concat('%', lower(cast(:search as string)), '%') OR " +
           "lower(t.accountNumber) LIKE concat('%', lower(cast(:search as string)), '%') OR " +
           "lower(t.mobileNumber) LIKE concat('%', lower(cast(:search as string)), '%'))")
    List<PayoutTransaction> findAllForAdmin(
            @Param("status") String status,
            @Param("startDate") LocalDateTime startDate,
            @Param("endDate") LocalDateTime endDate,
            @Param("search") String search,
            Sort sort);

    @Query("SELECT t FROM PayoutTransaction t WHERE " +
           "(cast(:status as string) IS NULL OR t.status = :status) " +
           "AND (cast(:startDate as timestamp) IS NULL OR t.createdAt >= :startDate) " +
           "AND (cast(:endDate as timestamp) IS NULL OR t.createdAt <= :endDate) " +
           "AND (lower(t.orderId) LIKE concat('%', lower(cast(:search as string)), '%') OR " +
           "lower(t.utr) LIKE concat('%', lower(cast(:search as string)), '%') OR " +
           "lower(t.beneficiaryName) LIKE concat('%', lower(cast(:search as string)), '%') OR " +
           "lower(t.accountNumber) LIKE concat('%', lower(cast(:search as string)), '%') OR " +
           "lower(t.mobileNumber) LIKE concat('%', lower(cast(:search as string)), '%') OR " +
           "t.userId IN :matchingUserIds)")
    List<PayoutTransaction> findAllForAdminWithUserIds(
            @Param("status") String status,
            @Param("startDate") LocalDateTime startDate,
            @Param("endDate") LocalDateTime endDate,
            @Param("search") String search,
            @Param("matchingUserIds") List<String> matchingUserIds,
            Sort sort);

    @Query("SELECT t FROM PayoutTransaction t WHERE t.userId IN :userIds")
    List<PayoutTransaction> findForScopedUsers(@Param("userIds") Collection<String> userIds);

    @Query("SELECT t FROM PayoutTransaction t WHERE t.userId IN :userIds " +
           "AND t.createdAt >= :startDate AND t.createdAt <= :endDate")
    List<PayoutTransaction> findForScopedUsersBetween(
            @Param("userIds") Collection<String> userIds,
            @Param("startDate") LocalDateTime startDate,
            @Param("endDate") LocalDateTime endDate);
}
