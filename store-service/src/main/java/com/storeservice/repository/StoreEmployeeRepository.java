package com.storeservice.repository;

import java.util.List;
import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import jakarta.persistence.LockModeType;
import org.springframework.data.repository.query.Param;
import org.springframework.data.jpa.repository.Query;
import org.springframework.stereotype.Repository;

import com.storeservice.model.StoreEmployee;
import com.storeservice.model.EmploymentStatus;

@Repository
public interface StoreEmployeeRepository
        extends JpaRepository<StoreEmployee, Long> {

    Optional<StoreEmployee> findByUserId(Long userId);

    Optional<StoreEmployee> findByEmployeeAccountId(Long employeeAccountId);

    Optional<StoreEmployee> findByEmployeeCodeIgnoreCase(
            String employeeCode
    );

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT employee FROM StoreEmployee employee WHERE UPPER(employee.employeeCode) = UPPER(:code)")
    Optional<StoreEmployee> findByEmployeeCodeIgnoreCaseForUpdate(@Param("code") String code);

    List<StoreEmployee> findAllByOrderByCreatedAtDesc();

    List<StoreEmployee> findByStore_IdOrderByCreatedAtDesc(
            Long storeId
    );

    List<StoreEmployee> findByStore_IdAndEmploymentStatus(
            Long storeId,
            EmploymentStatus employmentStatus
    );

    Optional<StoreEmployee>
    findTopByEmployeeCodeStartingWithOrderByEmployeeCodeDesc(
            String prefix
    );

    boolean existsByUserId(Long userId);

    boolean existsByEmployeeAccountId(Long employeeAccountId);

    boolean existsByEmployeeAccountIdAndIdNot(Long employeeAccountId, Long id);

    boolean existsByEmployeeCodeIgnoreCase(String employeeCode);

    boolean existsByEmployeeCodeIgnoreCaseAndIdNot(
            String employeeCode,
            Long employeeId
    );

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT employee FROM StoreEmployee employee WHERE employee.id = :id")
    Optional<StoreEmployee> findByIdForUpdate(@Param("id") Long id);
}