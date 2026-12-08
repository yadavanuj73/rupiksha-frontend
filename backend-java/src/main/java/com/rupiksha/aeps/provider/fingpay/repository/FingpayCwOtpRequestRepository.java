package com.rupiksha.aeps.provider.fingpay.repository;

import com.rupiksha.aeps.provider.fingpay.entity.FingpayCwOtpRequest;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public interface FingpayCwOtpRequestRepository extends JpaRepository<FingpayCwOtpRequest, Long> {

    Optional<FingpayCwOtpRequest> findByFpTransactionId(String fpTransactionId);

    Optional<FingpayCwOtpRequest> findByMerchantTxnId(String merchantTxnId);

    long countByUserIdAndCreatedAtAfter(UUID userId, LocalDateTime since);

    List<FingpayCwOtpRequest> findByUserIdAndStatus(UUID userId, FingpayCwOtpRequest.Status status);

    @Modifying
    @Query("UPDATE FingpayCwOtpRequest r SET r.status = :newStatus, r.updatedAt = :now " +
           "WHERE r.userId = :userId AND r.status = :oldStatus")
    int invalidatePendingByUserId(@Param("userId") UUID userId,
                                  @Param("oldStatus") FingpayCwOtpRequest.Status oldStatus,
                                  @Param("newStatus") FingpayCwOtpRequest.Status newStatus,
                                  @Param("now") LocalDateTime now);

    @Modifying
    @Query("UPDATE FingpayCwOtpRequest r SET r.status = 'CONSUMED', r.consumedAt = :now, " +
           "r.consumedTransactionId = :txnId, r.updatedAt = :now " +
           "WHERE r.id = :id AND r.status IN ('GENERATED', 'ONUS_NOT_REQUIRED')")
    int markConsumedAtomically(@Param("id") Long id,
                               @Param("txnId") String txnId,
                               @Param("now") LocalDateTime now);
}
