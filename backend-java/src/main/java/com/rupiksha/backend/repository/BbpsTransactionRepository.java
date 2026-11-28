package com.rupiksha.backend.repository;

import com.rupiksha.backend.domain.BbpsTransaction;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface BbpsTransactionRepository extends JpaRepository<BbpsTransaction, UUID> {
    Optional<BbpsTransaction> findByIdempotencyKey(String idempotencyKey);
    Optional<BbpsTransaction> findByMerchantRefNo(String merchantRefNo);
    Optional<BbpsTransaction> findByProviderTxnId(String providerTxnId);
    Optional<BbpsTransaction> findByRequestId(String requestId);
    java.util.List<BbpsTransaction> findByStatus(String status);

    @Query("SELECT b FROM BbpsTransaction b WHERE (:userId IS NULL OR b.user.id = :userId) " +
           "AND (:status IS NULL OR b.status = :status) " +
           "AND (:category IS NULL OR b.category = :category OR (lower(:category) = 'electricity' AND lower(b.category) IN ('electricity', 'prepaid meter')) OR (lower(:category) IN ('credit card', 'credit-card', 'creditcard') AND lower(b.category) IN ('credit card', 'creditcard')) OR (lower(:category) IN ('fastag', 'fast-tag', 'fast tag') AND lower(b.category) IN ('fastag', 'fast-tag', 'fast tag')) OR (lower(:category) IN ('agent collection', 'agent-collection', 'agent_collection', 'collection') AND lower(b.category) IN ('agent collection', 'agent-collection', 'agent_collection', 'collection'))) " +
           "AND (cast(:startDate as timestamp) IS NULL OR b.createdAt >= :startDate) " +
           "AND (cast(:endDate as timestamp) IS NULL OR b.createdAt <= :endDate) " +
           "AND (:search IS NULL OR " +
           "     lower(b.mobileNumber) LIKE concat('%', lower(cast(:search as string)), '%') OR " +
           "     lower(coalesce(b.consumerNumber, '')) LIKE concat('%', lower(cast(:search as string)), '%') OR " +
           "     lower(coalesce(b.vehicleNumber, '')) LIKE concat('%', lower(cast(:search as string)), '%') OR " +
           "     lower(coalesce(b.fastagTagId, '')) LIKE concat('%', lower(cast(:search as string)), '%') OR " +
           "     lower(coalesce(b.agentCode, '')) LIKE concat('%', lower(cast(:search as string)), '%') OR " +
           "     lower(coalesce(b.collectionRef, '')) LIKE concat('%', lower(cast(:search as string)), '%') OR " +
           "     lower(coalesce(b.agentName, '')) LIKE concat('%', lower(cast(:search as string)), '%') OR " +
           "     lower(coalesce(b.loanAccountNumber, '')) LIKE concat('%', lower(cast(:search as string)), '%') OR " +
           "     lower(coalesce(b.cardLastFour, '')) LIKE concat('%', lower(cast(:search as string)), '%') OR " +
           "     lower(coalesce(b.cardIssuer, '')) LIKE concat('%', lower(cast(:search as string)), '%') OR " +
           "     lower(coalesce(b.borrowerName, '')) LIKE concat('%', lower(cast(:search as string)), '%') OR " +
           "     lower(b.merchantRefNo) LIKE concat('%', lower(cast(:search as string)), '%') OR " +
           "     lower(coalesce(b.providerTxnId, '')) LIKE concat('%', lower(cast(:search as string)), '%') OR " +
           "     lower(b.billerName) LIKE concat('%', lower(cast(:search as string)), '%'))")
    Page<BbpsTransaction> findWithFilters(
            @Param("userId") UUID userId,
            @Param("status") String status,
            @Param("category") String category,
            @Param("startDate") Instant startDate,
            @Param("endDate") Instant endDate,
            @Param("search") String search,
            Pageable pageable
    );

    @Query("SELECT COUNT(b) FROM BbpsTransaction b WHERE (:userId IS NULL OR b.user.id = :userId) " +
           "AND (:category IS NULL OR b.category = :category OR (lower(:category) = 'electricity' AND lower(b.category) IN ('electricity', 'prepaid meter')) OR (lower(:category) IN ('credit card', 'credit-card', 'creditcard') AND lower(b.category) IN ('credit card', 'creditcard')) OR (lower(:category) IN ('fastag', 'fast-tag', 'fast tag') AND lower(b.category) IN ('fastag', 'fast-tag', 'fast tag')) OR (lower(:category) IN ('agent collection', 'agent-collection', 'agent_collection', 'collection') AND lower(b.category) IN ('agent collection', 'agent-collection', 'agent_collection', 'collection'))) " +
           "AND (:status IS NULL OR b.status = :status)")
    long countByUserCategoryAndStatus(@Param("userId") UUID userId, @Param("category") String category, @Param("status") String status);

    @Query("SELECT COUNT(b) FROM BbpsTransaction b WHERE (:userId IS NULL OR b.user.id = :userId) " +
           "AND (:status IS NULL OR b.status = :status)")
    long countByUserAndStatus(@Param("userId") UUID userId, @Param("status") String status);

    @Query("SELECT COUNT(b), COALESCE(SUM(b.amount), 0) FROM BbpsTransaction b " +
           "WHERE b.createdAt >= :startDate AND b.createdAt <= :endDate")
    java.util.List<Object[]> getAggregatedStats(
            @Param("startDate") Instant startDate,
            @Param("endDate") Instant endDate);

    @Query("SELECT COUNT(b), COALESCE(SUM(b.amount), 0) FROM BbpsTransaction b " +
           "WHERE b.createdAt >= :startDate AND b.createdAt <= :endDate AND b.status IN ('SUCCESS', 'PENDING', 'INITIATED')")
    java.util.List<Object[]> getAggregatedStatsNonFailed(
            @Param("startDate") Instant startDate,
            @Param("endDate") Instant endDate);

    @Query("SELECT b FROM BbpsTransaction b JOIN FETCH b.user LEFT JOIN FETCH b.txn WHERE b.user.id IN :userIds")
    List<BbpsTransaction> findForScopedUsers(@Param("userIds") Collection<UUID> userIds);

    @Query("SELECT b FROM BbpsTransaction b JOIN FETCH b.user LEFT JOIN FETCH b.txn WHERE b.user.id IN :userIds " +
           "AND b.createdAt >= :startDate AND b.createdAt <= :endDate")
    List<BbpsTransaction> findForScopedUsersBetween(
            @Param("userIds") Collection<UUID> userIds,
            @Param("startDate") Instant startDate,
            @Param("endDate") Instant endDate);

    @Query("SELECT b.txn.id FROM BbpsTransaction b WHERE b.user.id IN :userIds AND b.txn IS NOT NULL")
    List<UUID> findLinkedTxnIdsForUsers(@Param("userIds") Collection<UUID> userIds);
}
