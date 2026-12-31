package com.posservice.dashboard;

import com.posservice.dto.PosContextResponse;
import com.posservice.model.PosTransaction;
import com.posservice.security.PosUserPrincipal;
import com.posservice.service.PosStoreContextService;
import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class DashboardTest {
    private final Scope admin=new Scope(null,null,1,true,false);
    private final Scope manager=new Scope(1L,null,3,false,false);
    private final Scope cashier=new Scope(1L,2L,2,false,true);
    private final LocalDate day=LocalDate.of(2026,12,30);
    private JdbcTemplate db;
    private DrawerService drawer;
    private DashboardService service;

    @BeforeEach void setup() {
        JdbcDataSource ds=new JdbcDataSource();
        ds.setURL("jdbc:h2:mem:"+UUID.randomUUID()+";MODE=MySQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1");
        db=new JdbcTemplate(ds);
        var updates=mock(DashboardUpdates.class);
        drawer=new DrawerService(db,updates);
        service=new DashboardService(db,drawer,updates);
        for (String statement:"""
        CREATE TABLE pos_transactions(id bigint,store_id bigint,employee_account_id bigint,pos_transaction_number varchar,payment_method varchar,
        transaction_status varchar,payment_status varchar,inventory_deduction_status varchar,total_amount decimal(14,2),created_at timestamp,
        completed_at timestamp,payment_confirmed_at timestamp,cash_received decimal,change_returned decimal,payment_reference varchar);
        INSERT INTO pos_transactions VALUES
        (48,1,2,'a','CASH','PAYMENT_PENDING','SUCCESS','FAILED',110,'2026-12-30 17:00',null,'2026-12-30 17:11',150,40,null),
        (49,1,4,'b','UPI','COMPLETED','SUCCESS','SUCCESS',110,'2026-12-30 17:00','2026-12-30 17:11','2026-12-30 17:11',null,null,'u1'),
        (50,2,6,'c','CARD','COMPLETED','SUCCESS','SUCCESS',220,'2026-12-30 15:00','2026-12-30 15:01','2026-12-30 15:01',null,null,'card'),
        (51,1,2,'d','CASH','DRAFT','PENDING','PENDING',100,'2026-12-30 16:00',null,null,null,null,null),
        (52,1,2,'e','CASH','COMPLETED','SUCCESS','SUCCESS',330,'2026-12-30 18:30','2026-12-30 18:30','2026-12-30 18:30',330,0,null);
        CREATE TABLE invoices(pos_transaction_id bigint,invoice_number varchar);
        INSERT INTO invoices VALUES(49,'QM-49');
        CREATE TABLE qm_online(id bigint,store_id bigint,user_id bigint,payment_method varchar,order_status varchar,payment_status varchar,
        total_amount decimal(14,2),delivery_fee decimal,transaction_id varchar,order_date timestamp,paid_at timestamp);
        INSERT INTO qm_online VALUES
        (48,1,9,'CARD','CONFIRMED','SUCCESS',85,5,'online','2026-12-30 14:20','2026-12-30 14:21'),
        (50,null,8,null,'CONFIRMED','SUCCESS',99,0,null,'2026-12-30 00:00',null),
        (51,3,8,null,'CANCELLED','FAILED',50,0,null,'2026-12-30 00:00',null);
        CREATE TABLE qm_people(id bigint,store_id bigint,name varchar,role varchar,account_status varchar);
        INSERT INTO qm_people VALUES(2,1,'Cashier A','STORE_EMPLOYEE','ACTIVE'),(3,1,'Manager','STORE_MANAGER','ACTIVE');
        CREATE VIEW qm_team AS SELECT * FROM qm_people;
        CREATE TABLE qm_stores(id bigint);
        INSERT INTO qm_stores VALUES(1),(2),(3);
        CREATE TABLE qm_customers(id bigint,name varchar);
        CREATE TABLE qm_stock(store_id bigint,available_quantity decimal,name varchar);
        CREATE TABLE qm_refunds(id bigint auto_increment,channel varchar,sale_id bigint,amount decimal,confirmed_at timestamp,
        confirmed_by bigint,confirmation_ref varchar unique,shift_id bigint, unique(channel,sale_id));
        CREATE TABLE qm_drawer_owners(account_id bigint primary key);
        CREATE TABLE qm_shifts(id bigint auto_increment primary key,store_id bigint,account_id bigint,opening decimal(14,2),
        opened_at timestamp,closed_at timestamp,expected decimal(14,2),counted decimal(14,2),
        active_account bigint generated always as (case when closed_at is null then account_id end) unique);
        CREATE TABLE qm_shift_payments(sale_id bigint primary key,shift_id bigint,method varchar,amount decimal(14,2));
        CREATE TABLE qm_cash_movements(id bigint auto_increment,shift_id bigint,delta decimal(14,2),reason varchar,recorded_at timestamp,
        request_key varchar,unique(shift_id,request_key));
        """.split(";")) if(!statement.isBlank()) db.execute(statement);
    }
    private SalesReport report(Scope scope) {
        return (SalesReport)service.snapshot(scope,day,day,"ALL","ALL").get("sales");
    }

    @Test void checksAccountAndRejectsScopeEscalation(){
        var contexts=mock(PosStoreContextService.class);
        var access=new DashboardScope(db,contexts);
        var a=new PosUserPrincipal(2L,"a","STORE_EMPLOYEE");
        when(contexts.resolveContext(a,null)).thenReturn(new PosContextResponse(2L,"STORE_EMPLOYEE",1L,"A","B","CASHIER","Asia/Kolkata"));
        assertEquals(cashier,access.resolve(a,null,null));
        assertThrows(ResponseStatusException.class,()->access.resolve(a,null,4L));
        assertThrows(ResponseStatusException.class,()->access.resolve(new PosUserPrincipal(2L,"a","ADMIN"),null,null));
        db.update("UPDATE qm_people SET account_status='INACTIVE' WHERE id=2");
        assertThrows(ResponseStatusException.class,()->access.resolve(a,null,null));
    }
    @Test void aggregatesOnlyScopedSalesAndSeparatesReceiptOfFunds(){
        var all=report(admin);
        assertEquals(4,all.total.count);
        assertEquals(514,all.total.gross.intValueExact());
        assertEquals(624,all.total.collected.intValueExact());
        assertEquals(99,all.stores.get("unassigned").gross.intValueExact());
        assertEquals(110,all.trend.get("22").gross.intValueExact());
        var assigned=report(manager);
        assertEquals(195,assigned.total.gross.intValueExact());
        assertEquals(110,assigned.awaitingCompletion.intValueExact());
        var personal=report(cashier);
        assertEquals(1,personal.entries.size());
        assertEquals(0,personal.total.count);
        assertEquals(110,personal.total.collected.intValueExact());
        assertThrows(ResponseStatusException.class,()->service.detail(cashier,"POS",49));
        assertThrows(ResponseStatusException.class,()->service.detail(cashier,"ONLINE",48));
        assertThrows(ResponseStatusException.class,()->service.detail(manager,"POS",50));
        assertFalse(service.snapshot(cashier,day,day,"ALL","ALL").containsKey("stock"));
        assertEquals(85,((SalesReport)service.snapshot(manager,day,day,"ONLINE","CARD").get("sales")).total.gross.intValueExact());
    }
    private void payment(long id, String method) {
        PosTransaction t=new PosTransaction();
        t.setId(id); t.setStoreId(1L); t.setEmployeeAccountId(2L); t.setPaymentMethod(method);
        t.setTotalAmount(BigDecimal.valueOf(110)); drawer.recordPayment(t);
    }
    @Test void shiftBelongsToOneEmployeeAndCashExcludesElectronicPayments() {
        var open=drawer.act(cashier,new DrawerService.Action("OPEN",BigDecimal.TEN,null,null,null));
        Long id=((Number)open.get("id")).longValue();
        payment(48,"CASH"); payment(61,"UPI"); payment(62,"CARD");
        assertEquals(120,((Number)drawer.active(cashier).get("expected")).intValue());
        assertTrue(drawer.active(new Scope(1L,4L,4,false,true)).isEmpty());
        drawer.act(cashier,new DrawerService.Action("OUT",BigDecimal.TEN,id,"Float transfer","transaction1"));
        drawer.act(cashier,new DrawerService.Action("CLOSE",BigDecimal.valueOf(109),id,null,null));
        assertEquals(110,db.queryForObject("SELECT expected FROM qm_shifts",Integer.class));
        assertTrue(drawer.active(cashier).isEmpty());
        assertThrows(ResponseStatusException.class,()->drawer.act(manager,new DrawerService.Action("OPEN",BigDecimal.ONE,null,null,null)));
    }
    @Test void refundNeedsConfirmationAndOnlyAffectsConfirmationPeriod(){
        var c=new DashboardService.Confirmation("refund-49",BigDecimal.valueOf(110));
        assertThrows(ResponseStatusException.class,()->service.confirm(cashier,"POS",49,c));
        assertThrows(ResponseStatusException.class,()->service.confirm(manager,"POS",48,c));
        service.confirm(manager,"POS",49,c);
        assertThrows(ResponseStatusException.class,()->service.confirm(manager,"POS",49,c));
        db.update("UPDATE qm_refunds SET confirmed_at='2026-12-31 01:00'");
        assertEquals(195,report(manager).total.getNet().intValueExact());
        var tomorrow=(SalesReport)service.snapshot(manager,day.plusDays(1),day.plusDays(1),"ALL","UPI").get("sales");
        assertEquals(-110,tomorrow.total.getNet().intValueExact());
        assertEquals(0,tomorrow.total.count);
    }
}
