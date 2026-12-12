package com.rupiksha.backend.repository;

import com.rupiksha.backend.domain.PgWallet;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.math.BigDecimal;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface PgWalletRepository extends JpaRepository<PgWallet, UUID> {
    Optional<PgWallet> findByUserId(UUID userId);

    /**
     * Batch-load PG wallets for multiple user IDs in a single query.
     * Used by Admin Members listing to avoid N+1 queries.
     */
    @Query("select w from PgWallet w where w.user.id in :userIds")
    List<PgWallet> findByUserIdIn(@Param("userIds") Collection<UUID> userIds);

    @Query("select coalesce(sum(w.balance), 0) from PgWallet w")
    BigDecimal sumAllBalances();

    @Query("select coalesce(sum(w.balance), 0) from PgWallet w where w.user.id in :userIds")
    BigDecimal sumBalancesForUsers(@Param("userIds") Collection<UUID> userIds);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select w from PgWallet w where w.user.id = :userId")
    Optional<PgWallet> findByUserIdWithLock(@Param("userId") UUID userId);
}
