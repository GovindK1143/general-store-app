package com.posservice.service;

import com.posservice.client.StoreServiceClient;
import com.posservice.dto.InternalEmployeeAssignmentResponse;
import com.posservice.dto.InternalStoreResponse;
import com.posservice.dto.PosContextResponse;
import com.posservice.security.PosUserPrincipal;

import feign.FeignException;

import lombok.RequiredArgsConstructor;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

@Service
@RequiredArgsConstructor
public class PosStoreContextService {

    private final StoreServiceClient storeServiceClient;

    @Value("${quickmart.security.internal.store-service-key}")
    private String storeServiceKey;

    public PosContextResponse resolveContext(
            PosUserPrincipal principal,
            Long requestedStoreId) {

        if (principal == null) {
            throw new ResponseStatusException(
                    HttpStatus.UNAUTHORIZED,
                    "Authenticated POS employee is required"
            );
        }

        final Long storeId;
        String designation = null;

        if ("ADMIN".equals(principal.getRole())) {

            if (requestedStoreId == null || requestedStoreId <= 0) {
                throw new ResponseStatusException(
                        HttpStatus.BAD_REQUEST,
                        "ADMIN must provide a storeId to open a POS context"
                );
            }

            storeId = requestedStoreId;

        } else if ("STORE_MANAGER".equals(principal.getRole())
                || "STORE_EMPLOYEE".equals(principal.getRole())) {

            InternalEmployeeAssignmentResponse assignment =
                    getAssignment(principal.getEmployeeAccountId());

            if (assignment.employeeAccountId() == null
                    || !principal.getEmployeeAccountId()
                    .equals(assignment.employeeAccountId())
                    || assignment.storeId() == null
                    || !"ACTIVE".equalsIgnoreCase(
                    assignment.employmentStatus())) {

                throw new ResponseStatusException(
                        HttpStatus.FORBIDDEN,
                        "An active store assignment is required for POS access"
                );
            }

            storeId = assignment.storeId();
            designation = assignment.designation();
            if (("STORE_EMPLOYEE".equals(principal.getRole()) && !"CASHIER".equals(designation))
                    || ("STORE_MANAGER".equals(principal.getRole()) && !"STORE_MANAGER".equals(designation))) {
                throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Assignment does not permit this workspace");
            }

            if (requestedStoreId != null
                    && !requestedStoreId.equals(storeId)) {

                throw new ResponseStatusException(
                        HttpStatus.FORBIDDEN,
                        "You cannot access another store's POS"
                );
            }

        } else {

            throw new ResponseStatusException(
                    HttpStatus.FORBIDDEN,
                    "This role is not permitted to access POS"
            );
        }

        InternalStoreResponse store = getStore(storeId);

        if (store.id() == null || !storeId.equals(store.id())) {

            throw new ResponseStatusException(
                    HttpStatus.BAD_GATEWAY,
                    "Store Service returned an invalid store response"
            );
        }

        if (!"ACTIVE".equalsIgnoreCase(store.status())) {

            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "POS is unavailable because this store is not active"
            );
        }

        return new PosContextResponse(
                principal.getEmployeeAccountId(),
                principal.getRole(),
                store.id(),
                store.storeCode(),
                store.storeName(),
                designation,
                store.timezone()
        );
    }

    private InternalEmployeeAssignmentResponse getAssignment(
            Long employeeAccountId) {

        try {

            return storeServiceClient
                    .getActiveEmployeeAssignmentByEmployeeAccount(
                            employeeAccountId,
                            storeServiceKey
                    );

        } catch (FeignException.NotFound ex) {

            throw new ResponseStatusException(
                    HttpStatus.FORBIDDEN,
                    "No active store assignment found for this employee"
            );

        } catch (FeignException.Unauthorized
                 | FeignException.Forbidden ex) {

            throw new ResponseStatusException(
                    HttpStatus.BAD_GATEWAY,
                    "Store Service rejected POS service authentication"
            );

        } catch (FeignException ex) {

            throw new ResponseStatusException(
                    HttpStatus.BAD_GATEWAY,
                    "Unable to verify employee store assignment"
            );
        }
    }

    private InternalStoreResponse getStore(Long storeId) {

        try {

            return storeServiceClient.getStoreForPos(
                    storeId,
                    storeServiceKey
            );

        } catch (FeignException.NotFound ex) {

            throw new ResponseStatusException(
                    HttpStatus.NOT_FOUND,
                    "Store not found"
            );

        } catch (FeignException.Unauthorized
                 | FeignException.Forbidden ex) {

            throw new ResponseStatusException(
                    HttpStatus.BAD_GATEWAY,
                    "Store Service rejected POS service authentication"
            );

        } catch (FeignException ex) {

            throw new ResponseStatusException(
                    HttpStatus.BAD_GATEWAY,
                    "Unable to verify store details"
            );
        }
    }
}