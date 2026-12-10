package com.rupiksha.backend.repository;

import com.rupiksha.backend.domain.PgWallet;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;
import java.util.UUID;

public interface PgWalletRepository extends JpaRepository<PgWallet, UUID> {
    Optional<PgWallet> findByUserId(UUID userId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select w from PgWallet w where w.user.id = :userId")
    Optional<PgWallet> findByUserIdWithLock(@Param("userId") UUID userId);
}
