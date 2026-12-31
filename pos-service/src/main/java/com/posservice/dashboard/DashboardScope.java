package com.posservice.dashboard;

import com.posservice.security.PosUserPrincipal;
import com.posservice.service.PosStoreContextService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

record Scope(Long store, Long employee, long account, boolean admin, boolean cashier) {}

@Service
@RequiredArgsConstructor
class DashboardScope {
    private final JdbcTemplate db;
    private final PosStoreContextService contexts;

    Scope resolve(PosUserPrincipal user, Long requestedStore, Long employee) {
        if (user == null) throw denied();
        long account = user.getEmployeeAccountId();
        if (db.queryForObject("""
            SELECT COUNT(*) FROM qm_people WHERE id=? AND role=? AND account_status='ACTIVE'
            """, Integer.class, account, user.getRole()) != 1) throw denied();
        return switch (user.getRole()) {
            case "ADMIN" -> new Scope(requestedStore, employee, account, true, false);
            case "STORE_MANAGER" -> new Scope(contexts.resolveContext(user,requestedStore).storeId(),
                    employee, account, false, false);
            case "STORE_EMPLOYEE" -> {
                if (employee != null && employee != account) throw denied();
                yield new Scope(contexts.resolveContext(user,requestedStore).storeId(),account,account,false,true);
            }
            default -> throw denied();
        };
    }

    static ResponseStatusException denied() {
        return new ResponseStatusException(HttpStatus.FORBIDDEN,"Outside your dashboard access");
    }
}
