package com.rupiksha.backend.repository;

import com.rupiksha.backend.domain.Txn;
import com.rupiksha.backend.domain.TransactionStatus;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface TxnRepository extends JpaRepository<Txn, UUID> {
    Optional<Txn> findByIdempotencyKey(String idempotencyKey);
    Optional<Txn> findByProviderRef(String providerRef);
    List<Txn> findByUserIdOrderByCreatedAtDesc(UUID userId);
    
    Optional<Txn> findTopByUserIdAndServiceTypeOrderByCreatedAtDesc(UUID userId, String serviceType);
    Integer countByUserIdAndServiceType(UUID userId, String serviceType);

    @Query("SELECT t FROM Txn t WHERE t.user.id = :userId " +
           "AND (cast(:serviceType as string) IS NULL OR t.serviceType = cast(:serviceType as string) OR (:isBbps = true AND t.serviceType LIKE 'BBPS_%')) " +
           "AND (cast(:status as string) IS NULL OR t.status = :status) " +
           "AND (cast(:startDate as timestamp) IS NULL OR t.createdAt >= :startDate) " +
           "AND (cast(:endDate as timestamp) IS NULL OR t.createdAt <= :endDate) " +
           "AND (cast(:provider as string) IS NULL OR lower(t.providerRef) = lower(cast(:provider as string)) OR lower(t.serviceType) LIKE concat('%', lower(cast(:provider as string)), '%') OR (cast(:provider as string) = 'Airtel' AND lower(t.providerRef) LIKE '%airtel%') OR (cast(:provider as string) = 'Fingpay' AND lower(t.providerRef) LIKE '%fingpay%')) " +
           "AND (cast(:search as string) IS NULL OR lower(t.providerRef) LIKE concat('%', lower(cast(:search as string)), '%') OR lower(t.idempotencyKey) LIKE concat('%', lower(cast(:search as string)), '%'))")
    Page<Txn> findWithFilters(
            @org.springframework.data.repository.query.Param("userId") UUID userId,
            @org.springframework.data.repository.query.Param("serviceType") String serviceType,
            @org.springframework.data.repository.query.Param("isBbps") Boolean isBbps,
            @org.springframework.data.repository.query.Param("status") TransactionStatus status,
            @org.springframework.data.repository.query.Param("provider") String provider,
            @org.springframework.data.repository.query.Param("startDate") Instant startDate,
            @org.springframework.data.repository.query.Param("endDate") Instant endDate,
            @org.springframework.data.repository.query.Param("search") String search,
            Pageable pageable);

    @Query("SELECT t FROM Txn t WHERE t.user.id = :userId " +
           "AND (cast(:serviceType as string) IS NULL OR t.serviceType = cast(:serviceType as string) OR (:isBbps = true AND t.serviceType LIKE 'BBPS_%')) " +
           "AND (cast(:status as string) IS NULL OR t.status = :status) " +
           "AND (cast(:startDate as timestamp) IS NULL OR t.createdAt >= :startDate) " +
           "AND (cast(:endDate as timestamp) IS NULL OR t.createdAt <= :endDate) " +
           "AND (cast(:provider as string) IS NULL OR lower(t.providerRef) = lower(cast(:provider as string)) OR lower(t.serviceType) LIKE concat('%', lower(cast(:provider as string)), '%') OR (cast(:provider as string) = 'Airtel' AND lower(t.providerRef) LIKE '%airtel%') OR (cast(:provider as string) = 'Fingpay' AND lower(t.providerRef) LIKE '%fingpay%')) " +
           "AND (cast(:search as string) IS NULL OR lower(t.providerRef) LIKE concat('%', lower(cast(:search as string)), '%') OR lower(t.idempotencyKey) LIKE concat('%', lower(cast(:search as string)), '%'))")
    List<Txn> findAllWithFilters(
            @org.springframework.data.repository.query.Param("userId") UUID userId,
            @org.springframework.data.repository.query.Param("serviceType") String serviceType,
            @org.springframework.data.repository.query.Param("isBbps") Boolean isBbps,
            @org.springframework.data.repository.query.Param("status") TransactionStatus status,
            @org.springframework.data.repository.query.Param("provider") String provider,
            @org.springframework.data.repository.query.Param("startDate") Instant startDate,
            @org.springframework.data.repository.query.Param("endDate") Instant endDate,
            @org.springframework.data.repository.query.Param("search") String search,
            Sort sort);

    @Query("SELECT t FROM Txn t WHERE (:userId IS NULL OR t.user.id = :userId) " +
           "AND (cast(:serviceType as string) IS NULL OR t.serviceType = cast(:serviceType as string) OR (:isBbps = true AND t.serviceType LIKE 'BBPS_%')) " +
           "AND (cast(:status as string) IS NULL OR t.status = :status) " +
           "AND (cast(:startDate as timestamp) IS NULL OR t.createdAt >= :startDate) " +
           "AND (cast(:endDate as timestamp) IS NULL OR t.createdAt <= :endDate) " +
           "AND (cast(:provider as string) IS NULL OR lower(t.providerRef) = lower(cast(:provider as string)) OR lower(t.serviceType) LIKE concat('%', lower(cast(:provider as string)), '%') OR (cast(:provider as string) = 'Airtel' AND lower(t.providerRef) LIKE '%airtel%') OR (cast(:provider as string) = 'Fingpay' AND lower(t.providerRef) LIKE '%fingpay%')) " +
           "AND (cast(:search as string) IS NULL OR lower(t.providerRef) LIKE concat('%', lower(cast(:search as string)), '%') OR lower(t.idempotencyKey) LIKE concat('%', lower(cast(:search as string)), '%') OR lower(t.user.mobile) LIKE concat('%', lower(cast(:search as string)), '%') OR (t.user.partyCode IS NOT NULL AND lower(t.user.partyCode) LIKE concat('%', lower(cast(:search as string)), '%')) OR lower(t.user.username) LIKE concat('%', lower(cast(:search as string)), '%') OR lower(t.user.fullName) LIKE concat('%', lower(cast(:search as string)), '%'))")
    Page<Txn> findForAdmin(
            @org.springframework.data.repository.query.Param("userId") UUID userId,
            @org.springframework.data.repository.query.Param("serviceType") String serviceType,
            @org.springframework.data.repository.query.Param("isBbps") Boolean isBbps,
            @org.springframework.data.repository.query.Param("status") TransactionStatus status,
            @org.springframework.data.repository.query.Param("provider") String provider,
            @org.springframework.data.repository.query.Param("startDate") Instant startDate,
            @org.springframework.data.repository.query.Param("endDate") Instant endDate,
            @org.springframework.data.repository.query.Param("search") String search,
            Pageable pageable);

    @Query("SELECT t FROM Txn t WHERE (:userId IS NULL OR t.user.id = :userId) " +
           "AND (cast(:serviceType as string) IS NULL OR t.serviceType = cast(:serviceType as string) OR (:isBbps = true AND t.serviceType LIKE 'BBPS_%')) " +
           "AND (cast(:status as string) IS NULL OR t.status = :status) " +
           "AND (cast(:startDate as timestamp) IS NULL OR t.createdAt >= :startDate) " +
           "AND (cast(:endDate as timestamp) IS NULL OR t.createdAt <= :endDate) " +
           "AND (cast(:provider as string) IS NULL OR lower(t.providerRef) = lower(cast(:provider as string)) OR lower(t.serviceType) LIKE concat('%', lower(cast(:provider as string)), '%') OR (cast(:provider as string) = 'Airtel' AND lower(t.providerRef) LIKE '%airtel%') OR (cast(:provider as string) = 'Fingpay' AND lower(t.providerRef) LIKE '%fingpay%')) " +
           "AND (cast(:search as string) IS NULL OR lower(t.providerRef) LIKE concat('%', lower(cast(:search as string)), '%') OR lower(t.idempotencyKey) LIKE concat('%', lower(cast(:search as string)), '%') OR lower(t.user.mobile) LIKE concat('%', lower(cast(:search as string)), '%') OR (t.user.partyCode IS NOT NULL AND lower(t.user.partyCode) LIKE concat('%', lower(cast(:search as string)), '%')) OR lower(t.user.username) LIKE concat('%', lower(cast(:search as string)), '%') OR lower(t.user.fullName) LIKE concat('%', lower(cast(:search as string)), '%'))")
    List<Txn> findAllForAdmin(
            @org.springframework.data.repository.query.Param("userId") UUID userId,
            @org.springframework.data.repository.query.Param("serviceType") String serviceType,
            @org.springframework.data.repository.query.Param("isBbps") Boolean isBbps,
            @org.springframework.data.repository.query.Param("status") TransactionStatus status,
            @org.springframework.data.repository.query.Param("provider") String provider,
            @org.springframework.data.repository.query.Param("startDate") Instant startDate,
            @org.springframework.data.repository.query.Param("endDate") Instant endDate,
            @org.springframework.data.repository.query.Param("search") String search,
            Sort sort);

    @Query("SELECT COUNT(t), COALESCE(SUM(t.amount), 0) FROM Txn t " +
           "WHERE t.serviceType LIKE 'BBPS_%' AND t.createdAt >= :startDate AND t.createdAt <= :endDate")
    java.util.List<Object[]> getBbpsStats(
            @org.springframework.data.repository.query.Param("startDate") Instant startDate,
            @org.springframework.data.repository.query.Param("endDate") Instant endDate);

    @Query("SELECT t FROM Txn t JOIN FETCH t.user WHERE t.user.id IN :userIds")
    List<Txn> findForScopedUsers(@org.springframework.data.repository.query.Param("userIds") Collection<UUID> userIds);

    @Query("SELECT t FROM Txn t JOIN FETCH t.user WHERE t.user.id IN :userIds " +
           "AND t.createdAt >= :startDate AND t.createdAt <= :endDate")
    List<Txn> findForScopedUsersBetween(
            @org.springframework.data.repository.query.Param("userIds") Collection<UUID> userIds,
            @org.springframework.data.repository.query.Param("startDate") Instant startDate,
            @org.springframework.data.repository.query.Param("endDate") Instant endDate);
}



