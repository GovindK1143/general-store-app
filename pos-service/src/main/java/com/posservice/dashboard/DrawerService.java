package com.posservice.dashboard;

import com.posservice.model.PosTransaction;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Objects;

@Service
@RequiredArgsConstructor
public class DrawerService {
    private final JdbcTemplate db;
    private final DashboardUpdates updates;

    public record Action(String action, BigDecimal amount, Long shiftId, String reason, String requestKey) {}

    // All writers acquire this account's mutex first, even before the first shift exists.
    private Long lockShift(long owner,long store) {
        db.update("INSERT INTO qm_drawer_owners(account_id) VALUES (?) ON DUPLICATE KEY UPDATE account_id=?",
                owner,owner);
        return db.query("SELECT id,store_id FROM qm_shifts WHERE active_account=? FOR UPDATE", rs -> {
            if (!rs.next()) return null;
            if (rs.getLong("store_id") != store) throw conflict("Close the previous store shift first");
            return rs.getLong("id");
        },owner);
    }

    private Long open(long owner,long store,BigDecimal opening) {
        db.update("INSERT INTO qm_shifts(account_id,store_id,opening,opened_at) VALUES (?,?,?,?)",
                owner,store,opening,LocalDateTime.now(ZoneOffset.UTC));
        return lockShift(owner,store);
    }

    // Called only on the first payment transition in the checkout transaction.
    @Transactional(propagation=Propagation.MANDATORY)
    public void recordPayment(PosTransaction sale) {
        long owner=sale.getEmployeeAccountId();
        long store=sale.getStoreId();
        Long shift=lockShift(owner,store);
        if (shift==null) shift=open(owner,store,BigDecimal.ZERO);
        db.update("INSERT INTO qm_shift_payments(sale_id,shift_id,method,amount) VALUES (?,?,?,?)",
                sale.getId(),shift,sale.getPaymentMethod(),sale.getTotalAmount());
    }

    private static final String SHIFTS = """
        SELECT s.id,s.store_id,s.account_id,s.opening,s.opened_at,s.closed_at,s.counted,
          COALESCE(p.cash,0) AS cash, COALESCE(p.upi,0) AS upi, COALESCE(p.card,0) AS card,
          COALESCE(m.moved,0) AS moved, COALESCE(r.refunded,0) AS refunded,
          COALESCE(s.expected,s.opening+COALESCE(p.cash,0)+COALESCE(m.moved,0)-COALESCE(r.refunded,0)) AS expected
        FROM qm_shifts s LEFT JOIN
          (SELECT shift_id,SUM(CASE WHEN method='CASH' THEN amount ELSE 0 END) AS cash,
           SUM(CASE WHEN method='UPI' THEN amount ELSE 0 END) AS upi,
           SUM(CASE WHEN method='CARD' THEN amount ELSE 0 END) AS card FROM qm_shift_payments GROUP BY shift_id) p
           ON p.shift_id=s.id
        LEFT JOIN (SELECT shift_id,SUM(delta) AS moved FROM qm_cash_movements GROUP BY shift_id) m ON m.shift_id=s.id
        LEFT JOIN (SELECT shift_id,SUM(amount) AS refunded FROM qm_refunds WHERE shift_id IS NOT NULL GROUP BY shift_id) r
           ON r.shift_id=s.id
        """;

    Map<String,Object> active(Scope scope) {
        if (!scope.cashier()) return Map.of();
        var rows=db.queryForList(SHIFTS+" WHERE s.active_account=? AND s.store_id=?",scope.account(),scope.store());
        if(rows.isEmpty()) return Map.of();
        var shift=rows.get(0);
        shift.put("movements",db.queryForList("""
                SELECT delta,reason,recorded_at FROM qm_cash_movements WHERE shift_id=? ORDER BY id DESC
                """,shift.get("id")));
        return shift;
    }

    List<Map<String,Object>> shifts(Scope scope,LocalDateTime start,LocalDateTime end) {
        return db.queryForList(SHIFTS+"""
             WHERE (? IS NULL OR s.store_id=?) AND (? IS NULL OR s.account_id=?)
               AND s.opened_at<? AND (s.closed_at IS NULL OR s.closed_at>=?) ORDER BY s.id DESC
            """,scope.store(),scope.store(),scope.employee(),scope.employee(),end,start);
    }

    @Transactional(isolation=Isolation.READ_COMMITTED)
    public Map<String,Object> act(Scope scope,Action input) {
        if (!scope.cashier()) throw DashboardScope.denied();
        var amount=input.amount();
        if(amount==null || amount.signum()<0 || amount.scale()>2 || amount.precision()-amount.scale()>12
                || input.action()==null) throw invalid();
        Long id=lockShift(scope.account(),scope.store());
        if(!Objects.equals(input.shiftId(),id)) throw conflict("Shift changed. Refresh and reconcile first.");
        if("OPEN".equals(input.action())) {
            if(id!=null) throw conflict("A shift is already open");
            open(scope.account(),scope.store(),amount);
        } else {
            if(id==null) throw conflict("Open a shift first");
            var expected=(BigDecimal)active(scope).get("expected");
            switch(input.action()) {
                case "CLOSE" -> db.update("UPDATE qm_shifts SET closed_at=?,counted=?,expected=? WHERE id=?",
                        LocalDateTime.now(ZoneOffset.UTC),amount,expected,id);
                case "IN","OUT" -> {
                    if(input.reason()==null || input.reason().isBlank() || input.reason().length()>180
                            || input.requestKey()==null || !input.requestKey().matches("[a-zA-Z0-9-]{8,64}")
                            || amount.signum()==0) throw invalid();
                    var delta="OUT".equals(input.action()) ? amount.negate() : amount;
                    if(expected.add(delta).signum()<0) throw conflict("Cash out exceeds drawer balance");
                    db.update("""
                      INSERT INTO qm_cash_movements(shift_id,delta,reason,request_key,recorded_at) VALUES(?,?,?,?,?)
                      """,id,delta,input.reason().trim(),input.requestKey(),LocalDateTime.now(ZoneOffset.UTC));
                }
                default -> throw invalid();
            }
        }
        updates.changed();
        return active(scope);
    }

    Long payoutShift(long account,long store,BigDecimal amount) {
        Long shift=lockShift(account,store);
        if(shift==null) throw conflict("The original cashier must have an open shift for this cash payout");
        if(db.queryForObject(SHIFTS+" WHERE s.id=?",
                (rs,n)->rs.getBigDecimal("expected"),shift).compareTo(amount)<0) throw conflict("Insufficient cash");
        return shift;
    }

    static ResponseStatusException invalid() {
        return new ResponseStatusException(HttpStatus.BAD_REQUEST,"Check amount and required fields");
    }
    static ResponseStatusException conflict(String reason) {
        return new ResponseStatusException(HttpStatus.CONFLICT,reason);
    }
}
