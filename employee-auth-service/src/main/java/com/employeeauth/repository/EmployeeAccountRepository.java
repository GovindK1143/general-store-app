package com.employeeauth.repository;

import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;

import com.employeeauth.model.EmployeeAccount;

public interface EmployeeAccountRepository
        extends JpaRepository<EmployeeAccount, Long> {

    Optional<EmployeeAccount> findByEmailIgnoreCase(String email);

    boolean existsByEmailIgnoreCase(String email);
}
