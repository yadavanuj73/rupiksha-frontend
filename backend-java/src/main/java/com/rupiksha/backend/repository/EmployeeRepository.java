package com.rupiksha.backend.repository;

import com.rupiksha.backend.domain.Employee;
import com.rupiksha.backend.domain.EmployeeRole;
import com.rupiksha.backend.domain.EmployeeStatus;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface EmployeeRepository extends JpaRepository<Employee, UUID> {
    Optional<Employee> findByUsernameIgnoreCase(String username);

    Optional<Employee> findByEmployeeCodeIgnoreCase(String employeeCode);

    boolean existsByUsernameIgnoreCase(String username);

    boolean existsByEmployeeCodeIgnoreCase(String employeeCode);

    boolean existsByMobile(String mobile);

    boolean existsByEmailIgnoreCase(String email);

    List<Employee> findByReportingManagerId(UUID reportingManagerId);

    List<Employee> findByEmployeeRoleInAndStatus(Collection<EmployeeRole> roles, EmployeeStatus status);

    List<Employee> findAllByOrderByCreatedAtDesc();

    @Query("SELECT e FROM Employee e WHERE e.status = com.rupiksha.backend.domain.EmployeeStatus.ACTIVE AND (" +
           ":role IS NULL OR e.employeeRole = :role) AND (" +
           ":search IS NULL OR :search = '' OR " +
           "LOWER(e.fullName) LIKE LOWER(CONCAT('%', :search, '%')) OR " +
           "LOWER(e.employeeCode) LIKE LOWER(CONCAT('%', :search, '%')) OR " +
           "LOWER(e.username) LIKE LOWER(CONCAT('%', :search, '%')) OR " +
           "LOWER(e.mobile) LIKE LOWER(CONCAT('%', :search, '%')) OR " +
           "(e.territoryLabel IS NOT NULL AND LOWER(e.territoryLabel) LIKE LOWER(CONCAT('%', :search, '%'))) OR " +
           "LOWER(CAST(e.id AS string)) LIKE LOWER(CONCAT('%', :search, '%'))) " +
           "ORDER BY e.fullName ASC")
    Page<Employee> findActiveForMappingSearch(
            @Param("role") EmployeeRole role,
            @Param("search") String search,
            Pageable pageable
    );
}
