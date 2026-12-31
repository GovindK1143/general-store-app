package com.posservice.dashboard;

import org.springframework.context.ApplicationEventPublisher;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionalEventListener;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;
import java.io.IOException;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;

@Component
@EnableScheduling
public class DashboardUpdates {
    private final Set<SseEmitter> clients=ConcurrentHashMap.newKeySet();
    private final AtomicBoolean dirty=new AtomicBoolean();
    private final ApplicationEventPublisher events;
    public DashboardUpdates(ApplicationEventPublisher events) { this.events=events; }
    record Changed() {}
    public void changed() { events.publishEvent(new Changed()); }

    @TransactionalEventListener
    public void committed(Changed event) { dirty.set(true); }

    // No event payload, identifiers, credentials or amounts are forwarded to browsers.
    @KafkaListener(topics={"${quickmart.dashboard.inventory-topic:quickmart.inventory.events}",
                            "${quickmart.dashboard.payment-topic:payment.status.topic}"},
            groupId="qm-dashboard-${random.uuid}",autoStartup="${quickmart.dashboard.kafka:true}",
            properties={"auto.offset.reset=latest","enable.auto.commit=false","allow.auto.create.topics=false"})
    public void invalidate(org.apache.kafka.clients.consumer.ConsumerRecord<?,?> ignored) { dirty.set(true); }

    SseEmitter subscribe() {
        SseEmitter client=new SseEmitter(240000L);
        clients.add(client);
        client.onCompletion(()->clients.remove(client));
        client.onTimeout(()->clients.remove(client));
        client.onError(e->clients.remove(client));
        send(client,"ready");
        return client;
    }
    @Scheduled(fixedDelay=750)
    public void flush() {
        if(dirty.getAndSet(false)) clients.forEach(c->send(c,"refresh"));
    }
    @Scheduled(fixedDelay=15000)
    public void heartbeat() { clients.forEach(c->send(c,"ping")); }
    private void send(SseEmitter client,String event) {
        try { client.send(SseEmitter.event().data(event)); }
        catch(IOException | IllegalStateException e) { clients.remove(client); }
    }
}
