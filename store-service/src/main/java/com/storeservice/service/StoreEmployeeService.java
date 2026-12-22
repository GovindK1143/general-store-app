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

import com.storeservice.client.AuthUserClient;
import com.storeservice.dto.AuthUserResponse;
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
    private final AuthUserClient authUserClient;

    /**
     * Create an employee profile for a store.
     * Employee code is generated automatically from store and designation.
     */
    public StoreEmployeeResponse assignEmployee(
            Long storeId,
            StoreEmployeeRequest request,
            String authorization) {

        Store store = storeRepository.findByIdForUpdate(storeId)
                .orElseThrow(() ->
                        new StoreNotFoundException(
                                "Store not found with ID: " + storeId
                        )
                );

        Long userId = request.getUserId();

        if (employeeRepository.existsByUserId(userId)) {
            throw new EmployeeAssignmentConflictException(
                    "This user already has an employee profile"
            );
        }

        AuthUserResponse authUser = verifyAuthUser(
                userId,
                authorization
        );

        validateRoleAndDesignation(
                authUser.role(),
                request.getDesignation()
        );

        String employeeCode = generateEmployeeCode(
                store,
                request.getDesignation()
        );

        StoreEmployee employee = new StoreEmployee();

        employee.setUserId(authUser.userId());
        employee.setStore(store);
        employee.setEmployeeCode(employeeCode);
        employee.setDesignation(request.getDesignation());
        employee.setEmploymentStatus(EmploymentStatus.ACTIVE);

        LocalDateTime joinedAt = request.getJoinedAt();

        if (joinedAt == null) {
            joinedAt = LocalDateTime.now(
                    ZoneId.of(store.getTimezone())
            );
        }

        employee.setJoinedAt(joinedAt);

        return toResponse(employeeRepository.save(employee));
    }

    /**
     * Create the global Super Admin employee profile.
     * The ADMIN login account already exists in users_db.users.
     */
    public StoreEmployeeResponse createSuperAdminProfile(
            Long userId,
            String authorization) {

        if (employeeRepository.existsByUserId(userId)) {
            throw new EmployeeAssignmentConflictException(
                    "This user already has an employee profile"
            );
        }

        if (employeeRepository.existsByEmployeeCodeIgnoreCase(
                SUPER_ADMIN_CODE)) {

            throw new EmployeeAssignmentConflictException(
                    "Super Admin employee profile already exists"
            );
        }

        AuthUserResponse authUser = verifyAuthUser(
                userId,
                authorization
        );

        if (!"ADMIN".equals(authUser.role())) {
            throw new IllegalArgumentException(
                    "Only an ADMIN account can receive the SUPER_ADMIN profile"
            );
        }

        StoreEmployee employee = new StoreEmployee();

        employee.setUserId(userId);
        employee.setStore(null);
        employee.setEmployeeCode(SUPER_ADMIN_CODE);
        employee.setDesignation(EmployeeDesignation.SUPER_ADMIN);
        employee.setEmploymentStatus(EmploymentStatus.ACTIVE);
        employee.setJoinedAt(LocalDateTime.now(
                ZoneId.of("Asia/Kolkata")
        ));

        return toResponse(employeeRepository.save(employee));
    }

    /**
     * Update an employee's store or designation.
     * A new code is generated if either changes.
     */
    public StoreEmployeeResponse updateEmployee(
            Long employeeId,
            StoreEmployeeUpdateRequest request,
            String authorization) {

        StoreEmployee employee = employeeRepository.findById(employeeId)
                .orElseThrow(() ->
                        new StoreEmployeeNotFoundException(
                                "Employee profile not found: " + employeeId
                        )
                );

        if (employee.getDesignation() == EmployeeDesignation.SUPER_ADMIN) {
            throw new IllegalArgumentException(
                    "The global Super Admin profile cannot be assigned to a store"
            );
        }

        Store store = storeRepository.findByIdForUpdate(
                        request.getStoreId())
                .orElseThrow(() ->
                        new StoreNotFoundException(
                                "Store not found with ID: " + request.getStoreId()
                        )
                );

        AuthUserResponse authUser = verifyAuthUser(
                employee.getUserId(),
                authorization
        );

        validateRoleAndDesignation(
                authUser.role(),
                request.getDesignation()
        );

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

        StoreEmployee employee = employeeRepository.findById(employeeId)
                .orElseThrow(() ->
                        new StoreEmployeeNotFoundException(
                                "Employee profile not found: " + employeeId
                        )
                );

        employee.setEmploymentStatus(request.getStatus());

        return toResponse(employeeRepository.save(employee));
    }

    @Transactional(readOnly = true)
    public List<StoreEmployeeResponse> getAllEmployees() {

        return employeeRepository
                .findAllByOrderByCreatedAtDesc()
                .stream()
                .map(this::toResponse)
                .toList();
    }

    @Transactional(readOnly = true)
    public List<StoreEmployeeResponse> getEmployeesByStore(
            Long storeId) {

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

        StoreEmployee employee = employeeRepository
                .findById(employeeId)
                .orElseThrow(() ->
                        new StoreEmployeeNotFoundException(
                                "Employee profile not found: " + employeeId
                        )
                );

        return toResponse(employee);
    }

    /**
     * Code format:
     * M-CPP-001 = Cheepurupalli Manager
     * C-CPP-001 = Cheepurupalli Cashier
     * M-VZM-001 = Vizianagaram Manager
     * C-RAJ-001 = Rajam Cashier
     *
     * The store row is pessimistically locked before this method is called.
     */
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
                .findTopByEmployeeCodeStartingWithOrderByEmployeeCodeDesc(
                        prefix
                )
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

    private AuthUserResponse verifyAuthUser(
            Long userId,
            String authorization) {

        try {
            AuthUserResponse user =
                    authUserClient.getUserByIdForAdmin(
                            userId,
                            authorization
                    );

            if (user == null
                    || user.userId() == null
                    || !userId.equals(user.userId())
                    || user.role() == null) {

                throw new IllegalArgumentException(
                        "Auth Service returned an invalid user response"
                );
            }

            return user;

        } catch (FeignException.NotFound exception) {
            throw new StoreEmployeeNotFoundException(
                    "Auth Service user account not found: " + userId
            );

        } catch (FeignException.Unauthorized exception) {
            throw new ResponseStatusException(
                    HttpStatus.UNAUTHORIZED,
                    "Auth Service rejected the authentication token"
            );

        } catch (FeignException.Forbidden exception) {
            throw new ResponseStatusException(
                    HttpStatus.FORBIDDEN,
                    "ADMIN authorization is required to verify employee accounts"
            );

        } catch (FeignException exception) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_GATEWAY,
                    "Unable to verify employee account with Auth Service"
            );
        }
    }

    private void validateRoleAndDesignation(
            String role,
            EmployeeDesignation designation) {

        if (role == null || designation == null) {
            throw new IllegalArgumentException(
                    "Employee role and designation are required"
            );
        }

        boolean valid = switch (role) {
            case "STORE_MANAGER" ->
                    designation == EmployeeDesignation.STORE_MANAGER;

            case "STORE_EMPLOYEE" ->
                    designation == EmployeeDesignation.CASHIER
                            || designation == EmployeeDesignation.STOCK_CLERK
                            || designation == EmployeeDesignation.OTHER;

            default -> false;
        };

        if (!valid) {
            throw new IllegalArgumentException(
                    "Auth role " + role
                            + " is not compatible with designation "
                            + designation
            );
        }
    }

    private StoreEmployeeResponse toResponse(
            StoreEmployee employee) {

        Store store = employee.getStore();

        return new StoreEmployeeResponse(
                employee.getId(),
                employee.getUserId(),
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
                employee.getStore().getId(),
                employee.getDesignation().name(),
                employee.getEmploymentStatus().name()
        );
    }
}