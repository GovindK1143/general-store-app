package com.posservice.dashboard;

import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.namedparam.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import java.math.BigDecimal;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.*;
import java.util.*;
import static com.posservice.dashboard.SalesReport.Entry;

@Service
@RequiredArgsConstructor
public class DashboardService {
    private final JdbcTemplate db;
    private final DrawerService drawers;
    private final DashboardUpdates updates;
    static final ZoneId INDIA=ZoneId.of("Asia/Kolkata");

    private static LocalDateTime time(ResultSet rs,String key,boolean utc) throws SQLException {
        LocalDateTime t=rs.getObject(key,LocalDateTime.class);
        return utc && t!=null ? t.atOffset(ZoneOffset.UTC).atZoneSameInstant(INDIA).toLocalDateTime() : t;
    }
    private static LocalDateTime utc(LocalDateTime ist) {
        return ist.atZone(INDIA).withZoneSameInstant(ZoneOffset.UTC).toLocalDateTime();
    }
    private static final String POS="""
        SELECT t.id,t.store_id,t.employee_account_id AS employee,NULL AS customer,
          COALESCE(i.invoice_number,t.pos_transaction_number) AS bill,t.payment_method AS method,
          t.transaction_status AS state,t.payment_status,t.inventory_deduction_status AS inventory,t.total_amount,
          t.created_at AS placed,t.completed_at AS completed,t.payment_confirmed_at AS paid,
          t.cash_received,t.change_returned,t.payment_reference AS ref,0 AS delivery,
          r.confirmed_at,r.amount,r.confirmation_ref
        FROM pos_transactions t LEFT JOIN invoices i ON i.pos_transaction_id=t.id
        LEFT JOIN qm_refunds r ON r.sale_id=t.id AND r.channel='POS'
        WHERE t.transaction_status<>'DRAFT'
        AND (:employee IS NULL OR t.employee_account_id=:employee)
        AND (:store IS NULL OR t.store_id=:store)
        """;
    private static final String ONLINE="""
        SELECT t.id,t.store_id,NULL AS employee,t.user_id AS customer,
          CONCAT('WEB-',t.id) AS bill,t.payment_method AS method,t.order_status AS state,
          t.payment_status,NULL AS inventory,t.total_amount,t.order_date AS placed,
          COALESCE(t.paid_at,t.order_date) AS completed,COALESCE(t.paid_at,t.order_date) AS paid,
          NULL AS cash_received,NULL AS change_returned,t.transaction_id AS ref,t.delivery_fee AS delivery,
          r.confirmed_at,r.amount,r.confirmation_ref
        FROM qm_online t LEFT JOIN qm_refunds r ON r.sale_id=t.id AND r.channel='ONLINE'
        WHERE (:store IS NULL OR t.store_id=:store)
        """;

    private Entry row(ResultSet rs,boolean pos) throws SQLException {
        String state=rs.getString("state"),payment=rs.getString("payment_status");
        boolean paid="SUCCESS".equals(payment);
        boolean done=paid && (pos ? "COMPLETED".equals(state) && "SUCCESS".equals(rs.getString("inventory"))
                : Set.of("CONFIRMED","SHIPPED","OUT_FOR_DELIVERY","DELIVERED","COMPLETED").contains(state));
        return new Entry(rs.getLong("id"),pos?"POS":"ONLINE",rs.getObject("store_id",Long.class),
                rs.getObject("employee",Long.class),rs.getObject("customer",Long.class),rs.getString("bill"),
                Objects.toString(rs.getString("method"),"UNKNOWN"),state,payment,rs.getString("inventory"),
                rs.getBigDecimal("total_amount"),time(rs,"placed",pos),done?time(rs,"completed",pos):null,
                paid?time(rs,"paid",pos):null,time(rs,"confirmed_at",true),rs.getBigDecimal("amount"),
                rs.getString("confirmation_ref"),rs.getString("ref"),rs.getBigDecimal("cash_received"),
                rs.getBigDecimal("change_returned"),rs.getBigDecimal("delivery"));
    }
    private List<Entry> read(Scope scope,boolean pos,Long id,LocalDateTime start,LocalDateTime end) {
        if(!pos && (scope.cashier() || scope.employee()!=null)) throw DashboardScope.denied();
        var params=new MapSqlParameterSource().addValue("employee",scope.employee()).addValue("store",scope.store());
        String sql=pos?POS:ONLINE;
        if(id!=null) {
            sql+=" AND t.id=:id";
            params.addValue("id",id);
        } else {
            params.addValue("start",pos?utc(start):start).addValue("end",pos?utc(end):end)
                    .addValue("ut",utc(start)).addValue("until",utc(end));
            sql+=" AND ((r.confirmed_at>=:ut AND r.confirmed_at<:until) OR "+
                (pos?"""
                    (t.created_at>=:start AND t.created_at<:end)
                 OR (t.completed_at>=:start AND t.completed_at<:end)
                 OR (t.payment_confirmed_at>=:start AND t.payment_confirmed_at<:end)
                """:"""
                    (t.order_date>=:start AND t.order_date<:end) OR (t.paid_at>=:start AND t.paid_at<:end)
                """)+")";
        }
        return new NamedParameterJdbcTemplate(db).query(sql,params,(rs,n)->row(rs,pos));
    }

    @Transactional(readOnly=true,isolation=Isolation.REPEATABLE_READ)
    public Map<String,Object> snapshot(Scope scope,LocalDate from,LocalDate to,String channel,String method) {
        if(to.isBefore(from) || to.isAfter(from.plusDays(92)) || !Set.of("ALL","ONLINE","POS").contains(channel))
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"Choose a period of up to 93 days");
        if("ONLINE".equals(channel) && (scope.cashier() || scope.employee()!=null)) throw DashboardScope.denied();
        var start=from.atStartOfDay();
        var end=to.plusDays(1).atStartOfDay();
        var report=new SalesReport(start,end);
        List<Entry> entries=new ArrayList<>();
        if(!"ONLINE".equals(channel)) entries.addAll(read(scope,true,null,start,end));
        if(!"POS".equals(channel) && !scope.cashier() && scope.employee()==null)
            entries.addAll(read(scope,false,null,start,end));
        entries.sort(Comparator.comparing((Entry e)->e.refundAt()!=null?e.refundAt():
                e.completed()!=null?e.completed():e.placed()).reversed());
        entries.stream().filter(e->"ALL".equals(method)||e.method().equals(method)).forEach(report::accept);
        Map<String,Object> result=new LinkedHashMap<>();
        result.put("sales",report);
        result.put("drawer",drawers.active(scope));
        result.put("shifts",drawers.shifts(scope,utc(start),utc(end)));
        if(!scope.cashier()) {
            var id=scope.store();
            result.put("stores",scope.admin()?db.queryForList("SELECT * FROM qm_stores ORDER BY id"):db.queryForList("SELECT * FROM qm_stores WHERE id=?",id));
            result.put("people",db.queryForList("""
                    SELECT * FROM qm_team WHERE (? IS NULL OR store_id=?) ORDER BY name
                    """,id,id));
            result.put("stock",db.queryForList("""
                    SELECT * FROM qm_stock WHERE (? IS NULL OR store_id=?) ORDER BY available_quantity,name
                    """,id,id));
            if(scope.admin()) result.put("customers",db.queryForList("SELECT * FROM qm_customers ORDER BY name"));
        }
        result.put("asOf",LocalDateTime.now(INDIA));
        return result;
    }

    private Entry find(Scope scope,String channel,long id) {
        if(!Set.of("POS","ONLINE").contains(channel)) throw DrawerService.invalid();
        return read(scope,"POS".equals(channel),id,null,null).stream().findFirst()
                .orElseThrow(()->new ResponseStatusException(HttpStatus.NOT_FOUND,"Order not found"));
    }

    @Transactional(readOnly=true)
    public Map<String,Object> detail(Scope scope,String channel,long id) {
        var entry=find(scope,channel,id);
        var lines=db.queryForList("POS".equals(channel)?"""
                SELECT product_name_snapshot AS name,quantity,unit_price_inclusive AS price,line_total AS amount
                FROM pos_transaction_items WHERE pos_transaction_id=? ORDER BY id
                """:"""
                SELECT product_name AS name,quantity,unit_price AS price,subtotal AS amount
                FROM qm_online_lines WHERE order_id=?
                """,id);
        return Map.of("order",entry,"lines",lines);
    }

    public record Confirmation(String reference,BigDecimal amount) {}
    @Transactional(isolation=Isolation.READ_COMMITTED)
    public void confirm(Scope scope,String channel,long id,Confirmation input) {
        if(scope.cashier()) throw DashboardScope.denied();
        Entry e=find(scope,channel,id);
        if(input.reference()==null || !input.reference().trim().matches("[A-Za-z0-9._/-]{4,100}")
                || input.amount()==null || e.amount().compareTo(input.amount())!=0) throw DrawerService.invalid();
        if(e.completed()==null || e.refundAt()!=null) throw DrawerService.conflict("Unavailable for refund confirmation");
        Long shift="CASH".equals(e.method()) ? drawers.payoutShift(e.employee(),e.store(),e.amount()) : null;
        db.update("""
                INSERT INTO qm_refunds(channel,sale_id,confirmation_ref,amount,confirmed_at,confirmed_by,shift_id)
                VALUES (?,?,?,?,?,?,?)
                """,channel,id,input.reference().trim(),e.amount(),LocalDateTime.now(ZoneOffset.UTC),scope.account(),shift);
        updates.changed();
    }
}
