package com.storeservice.service;

import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import com.storeservice.client.EmployeeAuthClient;
import com.storeservice.dto.EmployeeAuthAccountCreateRequest;
import com.storeservice.dto.EmployeeAuthAccountResponse;
import com.storeservice.dto.InternalEmployeeAssignmentResponse;
import com.storeservice.dto.StoreEmployeeRequest;
import com.storeservice.dto.StoreEmployeeResponse;
import com.storeservice.dto.StoreEmployeeUpdateRequest;
import com.storeservice.dto.StoreEmployeeStatusRequest;
import com.storeservice.exception.EmployeeAssignmentConflictException;
import com.storeservice.exception.StoreEmployeeNotFoundException;
import com.storeservice.exception.StoreNotFoundException;
import com.storeservice.model.EmployeeDesignation;
import com.storeservice.model.EmploymentStatus;
import com.storeservice.model.Store;
import com.storeservice.model.StoreEmployee;
import com.storeservice.repository.StoreEmployeeRepository;
import com.storeservice.repository.StoreRepository;

import feign.FeignException;
import lombok.RequiredArgsConstructor;

@Service
@RequiredArgsConstructor
@Transactional
public class StoreEmployeeService {

    private static final String SUPER_ADMIN_CODE = "ADM-001";

    private static final Map<String, String> STORE_PREFIXES = Map.of(
            "QM-CPP-001", "CPP",
            "QM-VZM-001", "VZM",
            "QM-RAJ-001", "RAJ"
    );

    private final StoreRepository storeRepository;
    private final StoreEmployeeRepository employeeRepository;
    private final EmployeeAuthClient employeeAuthClient;

    /**
     * Creates an Employee Auth account and then creates or links
     * the corresponding Store Employee operational profile.
     *
     * If the Store profile operation fails, the newly created
     * Employee Auth account is deleted as compensation.
     */
    public StoreEmployeeResponse assignEmployee(
            Long storeId,
            StoreEmployeeRequest request) {

        Store store = storeRepository.findByIdForUpdate(storeId)
                .orElseThrow(() -> new StoreNotFoundException(
                        "Store not found with ID: " + storeId
                ));

        EmployeeDesignation designation = request.getDesignation();

        String employeeRole = resolveEmployeeRole(designation);

        StoreEmployee existingProfile = null;

        if (request.getExistingEmployeeProfileId() != null) {

            existingProfile = employeeRepository
                    .findByIdForUpdate(request.getExistingEmployeeProfileId())
                    .orElseThrow(() -> new StoreEmployeeNotFoundException(
                            "Existing employee profile not found: "
                                    + request.getExistingEmployeeProfileId()
                    ));

            validateExistingProfile(existingProfile, store, designation);

        } else {

            if (designation == EmployeeDesignation.SUPER_ADMIN) {
                throw new IllegalArgumentException(
                        "SUPER_ADMIN cannot be assigned to a store"
                );
            }
        }

        EmployeeAuthAccountResponse account =
                createEmployeeAuthAccount(request, employeeRole);

        if (account == null || account.employeeAccountId() == null) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_GATEWAY,
                    "Employee Auth Service returned an invalid account response"
            );
        }

        Long employeeAccountId = account.employeeAccountId();

        try {

            if (employeeRepository.existsByEmployeeAccountId(employeeAccountId)) {
                throw new EmployeeAssignmentConflictException(
                        "Employee Auth account is already linked to a Store profile"
                );
            }

            StoreEmployee employee;

            if (existingProfile != null) {

                employee = existingProfile;
                employee.setEmployeeAccountId(employeeAccountId);

            } else {

                String employeeCode = generateEmployeeCode(
                        store,
                        designation
                );

                employee = new StoreEmployee();

                // New employees do not have a customer user_id.
                employee.setUserId(null);

                employee.setEmployeeAccountId(employeeAccountId);
                employee.setStore(store);
                employee.setEmployeeCode(employeeCode);
                employee.setDesignation(designation);
                employee.setEmploymentStatus(EmploymentStatus.ACTIVE);

                LocalDateTime joinedAt = request.getJoinedAt();

                if (joinedAt == null) {
                    joinedAt = LocalDateTime.now(
                            ZoneId.of(store.getTimezone())
                    );
                }

                employee.setJoinedAt(joinedAt);
            }

            StoreEmployee saved = employeeRepository.saveAndFlush(employee);

            return toResponse(saved);

        } catch (RuntimeException storeProfileException) {

            compensateEmployeeAuthAccount(
                    employeeAccountId,
                    storeProfileException
            );

            throw storeProfileException;
        }
    }

    private EmployeeAuthAccountResponse createEmployeeAuthAccount(
            StoreEmployeeRequest request,
            String employeeRole) {

        try {

            EmployeeAuthAccountCreateRequest accountRequest =
                    new EmployeeAuthAccountCreateRequest(
                            request.getName().trim(),
                            request.getEmail().trim().toLowerCase(Locale.ROOT),
                            request.getTemporaryPassword(),
                            employeeRole
                    );

            return employeeAuthClient.createEmployeeAccount(accountRequest);

        } catch (FeignException.Conflict exception) {

            throw new EmployeeAssignmentConflictException(
                    "An Employee Auth account already exists with this email"
            );

        } catch (FeignException.BadRequest exception) {

            throw new IllegalArgumentException(
                    "Employee Auth rejected the account details"
            );

        } catch (FeignException.Unauthorized
                 | FeignException.Forbidden exception) {

            throw new ResponseStatusException(
                    HttpStatus.BAD_GATEWAY,
                    "Store Service was rejected by Employee Auth Service"
            );

        } catch (FeignException exception) {

            throw new ResponseStatusException(
                    HttpStatus.BAD_GATEWAY,
                    "Unable to create employee account in Employee Auth Service"
            );
        }
    }

    private void compensateEmployeeAuthAccount(
            Long employeeAccountId,
            RuntimeException originalException) {

        try {

            employeeAuthClient.deleteEmployeeAccount(employeeAccountId);

        } catch (Exception compensationException) {

            /*
             * Do not hide the original Store DB failure.
             * The account ID is included so the orphaned account
             * can be reconciled manually.
             */
            throw new ResponseStatusException(
                    HttpStatus.BAD_GATEWAY,
                    "Store profile creation failed and Employee Auth "
                            + "compensation also failed. Reconciliation required "
                            + "for employeeAccountId=" + employeeAccountId,
                    originalException
            );
        }
    }

    private void validateExistingProfile(
            StoreEmployee profile,
            Store store,
            EmployeeDesignation requestedDesignation) {

        if (profile.getDesignation() == EmployeeDesignation.SUPER_ADMIN) {
            throw new EmployeeAssignmentConflictException(
                    "The Super Admin profile cannot be used for store employee provisioning"
            );
        }

        if (profile.getEmployeeAccountId() != null) {
            throw new EmployeeAssignmentConflictException(
                    "This employee profile is already linked to an Employee Auth account"
            );
        }

        if (profile.getStore() == null
                || !profile.getStore().getId().equals(store.getId())) {

            throw new EmployeeAssignmentConflictException(
                    "The selected existing employee profile belongs to another store"
            );
        }

        if (profile.getDesignation() != requestedDesignation) {
            throw new EmployeeAssignmentConflictException(
                    "Requested designation does not match the existing employee profile"
            );
        }
    }

    private String resolveEmployeeRole(EmployeeDesignation designation) {

        if (designation == null) {
            throw new IllegalArgumentException("Employee designation is required");
        }

        return switch (designation) {

            case STORE_MANAGER -> "STORE_MANAGER";

            case CASHIER, STOCK_CLERK, OTHER -> "STORE_EMPLOYEE";

            case SUPER_ADMIN -> throw new IllegalArgumentException(
                    "SUPER_ADMIN cannot be provisioned through store employee creation"
            );
        };
    }

    /**
     * Links the authenticated Employee Auth ADMIN to the
     * pre-provisioned ADM-001 profile.
     */
    public StoreEmployeeResponse linkSuperAdminProfile(
            Long employeeAccountId,
            String email) {

        if (employeeAccountId == null || employeeAccountId <= 0
                || email == null || email.isBlank()) {
            throw new IllegalArgumentException(
                    "Authenticated employee identity is invalid"
            );
        }

        StoreEmployee profile = employeeRepository
                .findByEmployeeCodeIgnoreCaseForUpdate(SUPER_ADMIN_CODE)
                .orElseThrow(() -> new StoreEmployeeNotFoundException(
                        "Pre-provisioned Super Admin profile ADM-001 was not found"
                ));

        if (profile.getDesignation() != EmployeeDesignation.SUPER_ADMIN
                || profile.getStore() != null
                || profile.getEmploymentStatus() != EmploymentStatus.ACTIVE) {

            throw new EmployeeAssignmentConflictException(
                    "ADM-001 is not an active global Super Admin profile"
            );
        }

        if (profile.getEmployeeAccountId() != null
                && !profile.getEmployeeAccountId().equals(employeeAccountId)) {

            throw new EmployeeAssignmentConflictException(
                    "ADM-001 is already linked to another Employee Auth account"
            );
        }

        StoreEmployee existing = employeeRepository
                .findByEmployeeAccountId(employeeAccountId)
                .orElse(null);

        if (existing != null && !existing.getId().equals(profile.getId())) {
            throw new EmployeeAssignmentConflictException(
                    "This Employee Auth account is already linked to another Store profile"
            );
        }

        profile.setEmployeeAccountId(employeeAccountId);

        return toResponse(employeeRepository.save(profile));
    }

    /**
     * Updates store/designation without using the old Customer Auth service.
     * The Employee Auth role cannot be changed through this operation.
     */
    public StoreEmployeeResponse updateEmployee(
            Long employeeId,
            StoreEmployeeUpdateRequest request) {

        StoreEmployee employee = employeeRepository.findByIdForUpdate(employeeId)
                .orElseThrow(() -> new StoreEmployeeNotFoundException(
                        "Employee profile not found: " + employeeId
                ));

        if (employee.getDesignation() == EmployeeDesignation.SUPER_ADMIN) {
            throw new IllegalArgumentException(
                    "The global Super Admin profile cannot be assigned to a store"
            );
        }

        if (employee.getEmployeeAccountId() == null) {
            throw new EmployeeAssignmentConflictException(
                    "Employee profile is not linked to an Employee Auth account"
            );
        }

        String existingRole = resolveEmployeeRole(employee.getDesignation());
        String requestedRole = resolveEmployeeRole(request.getDesignation());

        if (!existingRole.equals(requestedRole)) {
            throw new IllegalArgumentException(
                    "Changing between STORE_MANAGER and STORE_EMPLOYEE roles "
                            + "requires an Employee Auth role update"
            );
        }

        Store store = storeRepository.findByIdForUpdate(request.getStoreId())
                .orElseThrow(() -> new StoreNotFoundException(
                        "Store not found with ID: " + request.getStoreId()
                ));

        boolean assignmentChanged =
                employee.getStore() == null
                        || !employee.getStore().getId().equals(store.getId())
                        || employee.getDesignation() != request.getDesignation();

        if (assignmentChanged) {
            employee.setEmployeeCode(
                    generateEmployeeCode(store, request.getDesignation())
            );
        }

        employee.setStore(store);
        employee.setDesignation(request.getDesignation());

        return toResponse(employeeRepository.save(employee));
    }

    public StoreEmployeeResponse updateEmploymentStatus(
            Long employeeId,
            StoreEmployeeStatusRequest request) {

        StoreEmployee employee = employeeRepository.findByIdForUpdate(employeeId)
                .orElseThrow(() -> new StoreEmployeeNotFoundException(
                        "Employee profile not found: " + employeeId
                ));

        employee.setEmploymentStatus(request.getStatus());

        return toResponse(employeeRepository.save(employee));
    }

    @Transactional(readOnly = true)
    public List<StoreEmployeeResponse> getAllEmployees() {

        return employeeRepository.findAllByOrderByCreatedAtDesc()
                .stream()
                .map(this::toResponse)
                .toList();
    }

    @Transactional(readOnly = true)
    public List<StoreEmployeeResponse> getEmployeesByStore(Long storeId) {

        if (!storeRepository.existsById(storeId)) {
            throw new StoreNotFoundException(
                    "Store not found with ID: " + storeId
            );
        }

        return employeeRepository
                .findByStore_IdOrderByCreatedAtDesc(storeId)
                .stream()
                .map(this::toResponse)
                .toList();
    }

    @Transactional(readOnly = true)
    public StoreEmployeeResponse getEmployeeById(Long employeeId) {

        StoreEmployee employee = employeeRepository.findById(employeeId)
                .orElseThrow(() -> new StoreEmployeeNotFoundException(
                        "Employee profile not found: " + employeeId
                ));

        return toResponse(employee);
    }

    private String generateEmployeeCode(
            Store store,
            EmployeeDesignation designation) {

        String storePrefix = STORE_PREFIXES.get(
                store.getStoreCode().toUpperCase(Locale.ROOT)
        );

        if (storePrefix == null) {
            throw new IllegalArgumentException(
                    "Employee code prefix is not configured for store: "
                            + store.getStoreCode()
            );
        }

        String rolePrefix = switch (designation) {
            case STORE_MANAGER -> "M";
            case CASHIER -> "C";
            case STOCK_CLERK -> "S";
            case OTHER -> "O";
            case SUPER_ADMIN -> throw new IllegalArgumentException(
                    "SUPER_ADMIN cannot be assigned to a store"
            );
        };

        String prefix = rolePrefix + "-" + storePrefix + "-";

        int nextNumber = employeeRepository
                .findTopByEmployeeCodeStartingWithOrderByEmployeeCodeDesc(prefix)
                .map(existing -> {
                    String suffix = existing.getEmployeeCode()
                            .substring(prefix.length());

                    try {
                        return Integer.parseInt(suffix) + 1;
                    } catch (NumberFormatException exception) {
                        throw new IllegalStateException(
                                "Invalid employee code sequence: "
                                        + existing.getEmployeeCode(),
                                exception
                        );
                    }
                })
                .orElse(1);

        if (nextNumber > 999) {
            throw new IllegalStateException(
                    "Employee code sequence exhausted for prefix " + prefix
            );
        }

        return prefix + String.format("%03d", nextNumber);
    }

    private StoreEmployeeResponse toResponse(StoreEmployee employee) {

        Store store = employee.getStore();

        return new StoreEmployeeResponse(
                employee.getId(),
                employee.getUserId(),
                employee.getEmployeeAccountId(),
                store == null ? null : store.getId(),
                store == null ? null : store.getStoreCode(),
                store == null ? null : store.getStoreName(),
                employee.getEmployeeCode(),
                employee.getDesignation(),
                employee.getEmploymentStatus(),
                employee.getJoinedAt(),
                employee.getCreatedAt(),
                employee.getUpdatedAt()
        );
    }

    @Transactional(readOnly = true)
    public InternalEmployeeAssignmentResponse getActiveAssignmentByEmployeeAccountId(
            Long employeeAccountId) {

        StoreEmployee employee = employeeRepository
                .findByEmployeeAccountId(employeeAccountId)
                .filter(e -> e.getEmploymentStatus() == EmploymentStatus.ACTIVE)
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.NOT_FOUND,
                        "No active store assignment found for employee account"
                ));

        if (employee.getStore() == null
                || employee.getDesignation() == EmployeeDesignation.SUPER_ADMIN) {

            throw new ResponseStatusException(
                    HttpStatus.NOT_FOUND,
                    "This employee does not have a store assignment"
            );
        }

        return new InternalEmployeeAssignmentResponse(
                employee.getUserId(),
                employee.getEmployeeAccountId(),
                employee.getStore().getId(),
                employee.getDesignation().name(),
                employee.getEmploymentStatus().name()
        );
    }

    /**
     * Legacy endpoint retained for existing integrations.
     * New employee accounts should use the employeeAccountId endpoint.
     */
    @Transactional(readOnly = true)
    public InternalEmployeeAssignmentResponse getActiveAssignmentByUserId(
            Long userId) {

        StoreEmployee employee = employeeRepository.findByUserId(userId)
                .filter(e -> e.getEmploymentStatus() == EmploymentStatus.ACTIVE)
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.NOT_FOUND,
                        "No active store assignment found for user"
                ));

        if (employee.getStore() == null
                || employee.getDesignation() == EmployeeDesignation.SUPER_ADMIN) {

            throw new ResponseStatusException(
                    HttpStatus.NOT_FOUND,
                    "This user does not have a store assignment"
            );
        }

        return new InternalEmployeeAssignmentResponse(
                employee.getUserId(),
                employee.getEmployeeAccountId(),
                employee.getStore().getId(),
                employee.getDesignation().name(),
                employee.getEmploymentStatus().name()
        );
    }
}