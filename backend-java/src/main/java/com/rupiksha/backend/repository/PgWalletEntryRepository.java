package com.rupiksha.backend.repository;

import com.rupiksha.backend.domain.PgWalletEntry;
import com.rupiksha.backend.domain.PgWalletEntryType;
import com.rupiksha.backend.domain.PgWalletTransactionSource;
import com.rupiksha.backend.domain.WalletTransactionStatus;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

public interface PgWalletEntryRepository extends JpaRepository<PgWalletEntry, UUID> {
    Optional<PgWalletEntry> findByIdempotencyKey(String idempotencyKey);
    Optional<PgWalletEntry> findByReferenceId(String referenceId);

    @Query("select e from PgWalletEntry e where " +
           "(:userId is null or e.user.id = :userId) and " +
           "(:entryType is null or e.entryType = :entryType) and " +
           "(:source is null or e.transactionSource = :source) and " +
           "(:status is null or e.status = :status) and " +
           "e.createdAt >= coalesce(:startDate, e.createdAt) and " +
           "e.createdAt <= coalesce(:endDate, e.createdAt) and " +
           "(:search is null or lower(e.referenceId) like :search or lower(e.description) like :search or " +
           "lower(coalesce(e.linkedBusinessTxnRef, '')) like :search or lower(coalesce(e.razorpayOrderId, '')) like :search or " +
           "lower(coalesce(e.razorpayPaymentId, '')) like :search)")
    Page<PgWalletEntry> findWithFilters(
            @Param("userId") UUID userId,
            @Param("entryType") PgWalletEntryType entryType,
            @Param("source") PgWalletTransactionSource source,
            @Param("status") WalletTransactionStatus status,
            @Param("startDate") Instant startDate,
            @Param("endDate") Instant endDate,
            @Param("search") String search,
            Pageable pageable);
}
