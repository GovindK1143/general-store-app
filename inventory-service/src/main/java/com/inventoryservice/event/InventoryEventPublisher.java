
package com.inventoryservice.event;

import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.support.SendResult;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
@Slf4j
public class InventoryEventPublisher {

    private final KafkaTemplate<String, String> inventoryKafkaTemplate;

    private final ObjectMapper objectMapper;

    @Value("${inventory.kafka.outbox-topic:quickmart.inventory.events}")
    private String outboxTopic;

    public void publish(
            String eventId,
            JsonNode payload
    ) throws Exception {

        if (eventId == null || eventId.isBlank()) {
            throw new IllegalArgumentException(
                    "Event ID is required"
            );
        }

        if (payload == null || payload.isNull()) {
            throw new IllegalArgumentException(
                    "Event payload cannot be null"
            );
        }

        final String message;

        try {
            message = objectMapper.writeValueAsString(payload);
        } catch (JsonProcessingException exception) {
            throw new IllegalStateException(
                    "Unable to serialize inventory event: " + eventId,
                    exception
            );
        }

        try {

            SendResult<String, String> result =
                    inventoryKafkaTemplate
                            .send(outboxTopic, eventId, message)
                            .get(130, TimeUnit.SECONDS);

            log.info(
                    "Inventory event published. eventId={}, topic={}, partition={}, offset={}",
                    eventId,
                    result.getRecordMetadata().topic(),
                    result.getRecordMetadata().partition(),
                    result.getRecordMetadata().offset()
            );

        } catch (InterruptedException exception) {

            Thread.currentThread().interrupt();

            throw new IllegalStateException(
                    "Interrupted while publishing inventory event: "
                            + eventId,
                    exception
            );

        } catch (ExecutionException | TimeoutException exception) {

            throw new IllegalStateException(
                    "Kafka publishing failed for inventory event: "
                            + eventId,
                    exception
            );
        }
    }
}
