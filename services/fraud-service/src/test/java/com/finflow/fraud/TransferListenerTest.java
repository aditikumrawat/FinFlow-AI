package com.finflow.fraud;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.apache.kafka.clients.consumer.KafkaConsumer;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.kafka.core.KafkaTemplate;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.kafka.KafkaContainer;
import org.testcontainers.postgresql.PostgreSQLContainer;

@SpringBootTest
@Testcontainers
class TransferListenerTest {
    @Container @ServiceConnection
    static final PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:18");
    @Container @ServiceConnection
    static final KafkaContainer kafka = new KafkaContainer("apache/kafka:4.1.1");

    @Autowired KafkaTemplate<Object, Object> producer;
    @Autowired JdbcClient db;

    @Test
    void duplicatesApplyOnceAndBadEventsAreParked() {
        String event = """
                {"transferId":"%s","senderWalletId":"%s","receiverWalletId":"%s","amount":"10.0000",
                 "currency":"INR","occurredAt":"2026-12-28T10:00:00+00:00"}"""
                .formatted(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID());
        String id = UUID.randomUUID().toString();
        send(id, event);
        send(id, event);
        send(UUID.randomUUID().toString(), "not json");

        try (var dlt = new KafkaConsumer<>(Map.<String, Object>of(
                "bootstrap.servers", kafka.getBootstrapServers(), "group.id", "test",
                "auto.offset.reset", "earliest"), new StringDeserializer(), new StringDeserializer())) {
            dlt.subscribe(List.of(TransferListener.TOPIC + ".dlt"));
            assertFalse(dlt.poll(Duration.ofSeconds(30)).isEmpty());
        }
        assertEquals(1, db.sql("SELECT count(*) FROM transfer_history").query(Integer.class).single());
    }

    private void send(String eventId, String value) {
        var record = new ProducerRecord<Object, Object>(TransferListener.TOPIC, "same-key", value);
        record.headers().add("id", eventId.getBytes());
        producer.send(record).join();
    }
}
