package com.inventoryservice.config;

import java.util.HashMap;
import java.util.Map;

import org.apache.kafka.clients.producer.ProducerConfig;
import org.apache.kafka.common.serialization.StringSerializer;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import org.springframework.kafka.core.DefaultKafkaProducerFactory;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.core.ProducerFactory;

@Configuration
public class KafkaProducerConfig {

    @Value("${spring.kafka.bootstrap-servers:localhost:9092}")
    private String bootstrapServers;

    // =========================================================
    // INVENTORY KAFKA PRODUCER FACTORY
    // =========================================================

    @Bean
    public ProducerFactory<String, String> inventoryProducerFactory() {

        Map<String, Object> properties = new HashMap<>();

        // Kafka broker configuration.
        properties.put(
                ProducerConfig.BOOTSTRAP_SERVERS_CONFIG,
                bootstrapServers
        );

        // Kafka message key serializer.
        properties.put(
                ProducerConfig.KEY_SERIALIZER_CLASS_CONFIG,
                StringSerializer.class
        );

        // Kafka message value serializer.
        properties.put(
                ProducerConfig.VALUE_SERIALIZER_CLASS_CONFIG,
                StringSerializer.class
        );

        // =====================================================
        // PRODUCER BLOCKING TIMEOUT
        // =====================================================

        /*
         * Limit the time spent waiting for Kafka metadata
         * or producer buffer availability.
         *
         * The InventoryEventPublisher subsequently waits
         * up to 130 seconds for the send result.
         */

        properties.put(
                ProducerConfig.MAX_BLOCK_MS_CONFIG,
                30000L
        );

        // =====================================================
        // PRODUCER RELIABILITY
        // =====================================================

        /*
         * Require acknowledgement from all in-sync replicas.
         */

        properties.put(
                ProducerConfig.ACKS_CONFIG,
                "all"
        );

        /*
         * Enable Kafka producer idempotence.
         */

        properties.put(
                ProducerConfig.ENABLE_IDEMPOTENCE_CONFIG,
                true
        );

        /*
         * Allow Kafka producer retries within the
         * configured delivery timeout.
         */

        properties.put(
                ProducerConfig.RETRIES_CONFIG,
                Integer.MAX_VALUE
        );

        /*
         * Compatible with producer idempotence.
         */

        properties.put(
                ProducerConfig.MAX_IN_FLIGHT_REQUESTS_PER_CONNECTION,
                5
        );

        // =====================================================
        // PRODUCER TIMEOUTS
        // =====================================================

        // Individual Kafka request timeout: 30 seconds.
        properties.put(
                ProducerConfig.REQUEST_TIMEOUT_MS_CONFIG,
                30000
        );

        // Total delivery timeout: 120 seconds.
        properties.put(
                ProducerConfig.DELIVERY_TIMEOUT_MS_CONFIG,
                120000
        );

        // Allow short message batching.
        properties.put(
                ProducerConfig.LINGER_MS_CONFIG,
                5
        );

        return new DefaultKafkaProducerFactory<>(properties);
    }

    // =========================================================
    // INVENTORY KAFKA TEMPLATE
    // =========================================================

    @Bean
    public KafkaTemplate<String, String> inventoryKafkaTemplate() {

        return new KafkaTemplate<>(
                inventoryProducerFactory()
        );
    }
}