package com.posservice.dashboard;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.*;

final class SalesReport {
    static final BigDecimal ZERO=BigDecimal.ZERO;
    record Entry(long id, String channel, Long store, Long employee, Long customer,
                 String number, String method, String status, String payment, String inventory,
                 BigDecimal amount, LocalDateTime placed, LocalDateTime completed, LocalDateTime paid,
                 LocalDateTime refundAt, BigDecimal refund, String confirmation, String reference,
                 BigDecimal cashReceived, BigDecimal changeReturned, BigDecimal delivery) {}

    static class Totals {
        public int count;
        public int payments;
        public int refundCount;
        public BigDecimal gross=ZERO;
        public BigDecimal collected=ZERO;
        public BigDecimal refunded=ZERO;
        public BigDecimal getNet() { return gross.subtract(refunded); }
        public BigDecimal getNetCollected() { return collected.subtract(refunded); }
        void sale(BigDecimal amount) { count++; gross=gross.add(amount); }
        void pay(BigDecimal amount) { payments++; collected=collected.add(amount); }
        void refund(BigDecimal amount) { refundCount++; refunded=refunded.add(amount); }
    }
    public final Totals total=new Totals();
    public final Map<String,Totals> stores=new LinkedHashMap<>(), employees=new LinkedHashMap<>(),
            channels=new LinkedHashMap<>(), methods=new LinkedHashMap<>(), trend=new TreeMap<>();
    public final List<Entry> entries=new ArrayList<>();
    public BigDecimal awaitingCompletion=ZERO;
    public int pendingCount;
    private final LocalDateTime from,to;
    SalesReport(LocalDateTime from,LocalDateTime to) { this.from=from; this.to=to; }
    private boolean in(LocalDateTime at) {return at!=null && !at.isBefore(from) && at.isBefore(to);}
    private Totals bucket(LocalDateTime time) {
        String key=from.toLocalDate().plusDays(1).equals(to.toLocalDate())
                ? String.format(Locale.ROOT,"%02d",time.getHour()) : time.toLocalDate().toString();
        return trend.computeIfAbsent(key,x->new Totals());
    }
    void accept(Entry row) {
        boolean sale=in(row.completed), pay=in(row.paid), refund=in(row.refundAt);
        if(!(sale || pay || refund || in(row.placed))) return;
        entries.add(row);
        var groups=new ArrayList<>(List.of(total,
                stores.computeIfAbsent(Objects.toString(row.store,"unassigned"),k->new Totals()),
                channels.computeIfAbsent(row.channel,k->new Totals()),
                methods.computeIfAbsent(row.method,k->new Totals())));
        if(row.employee!=null) groups.add(employees.computeIfAbsent(row.employee.toString(),k->new Totals()));
        if(sale) bucket(row.completed).sale(row.amount);
        if(pay) bucket(row.paid).pay(row.amount);
        if(refund) bucket(row.refundAt).refund(row.refund);
        for(var group:groups) {
            if(sale) group.sale(row.amount);
            if(pay) group.pay(row.amount);
            if(refund) group.refund(row.refund);
        }
        if(pay && row.completed==null && row.refundAt==null) {
            awaitingCompletion=awaitingCompletion.add(row.amount);
            pendingCount++;
        }
    }
}
