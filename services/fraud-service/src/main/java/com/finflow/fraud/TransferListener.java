package com.finflow.fraud;

import java.nio.charset.StandardCharsets;
import java.util.UUID;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

@Component
public class TransferListener {
    static final String TOPIC = "transfer.completed.v1";
    private final JdbcClient db;

    TransferListener(JdbcClient db) {
        this.db = db;
    }

    /** Delivery is at least once, so the event ID and the work commit together. */
    @Transactional
    @KafkaListener(topics = TOPIC)
    public void on(ConsumerRecord<String, String> record) {
        UUID eventId = UUID.fromString(new String(record.headers().lastHeader("id").value(), StandardCharsets.UTF_8));
        if (db.sql("INSERT INTO processed_events VALUES (?) ON CONFLICT DO NOTHING").param(eventId).update() == 0) {
            return;
        }
        db.sql("""
                INSERT INTO transfer_history
                SELECT (j->>'transferId')::uuid, (j->>'senderWalletId')::uuid, (j->>'receiverWalletId')::uuid,
                       (j->>'amount')::numeric, j->>'currency', (j->>'occurredAt')::timestamptz
                FROM (SELECT ?::jsonb AS j) s""").param(record.value()).update();
    }
}
