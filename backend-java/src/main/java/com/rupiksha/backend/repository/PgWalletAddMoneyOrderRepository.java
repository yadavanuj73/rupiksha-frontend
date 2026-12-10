package com.rupiksha.backend.repository;

import com.rupiksha.backend.domain.PgWalletAddMoneyOrder;
import com.rupiksha.backend.domain.PgWalletOrderStatus;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;
import java.util.UUID;

public interface PgWalletAddMoneyOrderRepository extends JpaRepository<PgWalletAddMoneyOrder, UUID> {
    Optional<PgWalletAddMoneyOrder> findByRazorpayOrderId(String razorpayOrderId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select o from PgWalletAddMoneyOrder o where o.razorpayOrderId = :orderId")
    Optional<PgWalletAddMoneyOrder> findByRazorpayOrderIdWithLock(@Param("orderId") String orderId);

    boolean existsByRazorpayPaymentId(String razorpayPaymentId);

    Optional<PgWalletAddMoneyOrder> findTopByUserIdAndStatusOrderByCreatedAtDesc(UUID userId, PgWalletOrderStatus status);
}
