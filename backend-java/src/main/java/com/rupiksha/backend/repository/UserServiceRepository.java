package com.rupiksha.backend.repository;

import com.rupiksha.backend.domain.ServiceType;
import com.rupiksha.backend.domain.UserService;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public interface UserServiceRepository extends JpaRepository<UserService, UUID> {
    List<UserService> findByUserId(UUID userId);
    Optional<UserService> findByUserIdAndServiceType(UUID userId, ServiceType serviceType);
    boolean existsByUserIdAndServiceType(UUID userId, ServiceType serviceType);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT us FROM UserService us WHERE us.user.id = :userId AND us.serviceType = :serviceType")
    Optional<UserService> findByUserIdAndServiceTypeForUpdate(@Param("userId") UUID userId, @Param("serviceType") ServiceType serviceType);
}
