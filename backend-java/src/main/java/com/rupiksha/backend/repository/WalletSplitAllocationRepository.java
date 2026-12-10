package com.rupiksha.backend.repository;

import com.rupiksha.backend.domain.WalletSplitAllocation;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;
import java.util.UUID;

public interface WalletSplitAllocationRepository extends JpaRepository<WalletSplitAllocation, UUID> {
    Optional<WalletSplitAllocation> findByBusinessTxnRef(String businessTxnRef);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select a from WalletSplitAllocation a where a.businessTxnRef = :ref")
    Optional<WalletSplitAllocation> findByBusinessTxnRefWithLock(@Param("ref") String ref);
}
