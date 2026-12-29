package com.finflow.cases;

import java.nio.charset.StandardCharsets;
import java.util.UUID;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

@Component
public class RiskListener {
    static final String TOPIC = "risk.assessed.v1";
    private final JdbcClient db;

    RiskListener(JdbcClient db) {
        this.db = db;
    }

    @Transactional
    @KafkaListener(topics = TOPIC)
    public void on(ConsumerRecord<String, String> record) {
        UUID eventId = UUID.fromString(new String(record.headers().lastHeader("id").value(), StandardCharsets.UTF_8));
        if (db.sql("INSERT INTO processed_events VALUES (?) ON CONFLICT DO NOTHING").param(eventId).update() == 0) {
            return;
        }
        // One case per transfer, and its event, in a single statement.
        db.sql("""
                WITH opened AS (
                  INSERT INTO cases (transfer_id, sender_wallet_id, score, reasons)
                  SELECT (j->>'transferId')::uuid, (j->>'senderWalletId')::uuid, (j->>'score')::int, j->>'reasons'
                  FROM (SELECT ?::jsonb AS j) s WHERE (j->>'flagged')::boolean
                  ON CONFLICT (transfer_id) DO NOTHING RETURNING id, transfer_id)
                INSERT INTO outbox_events (aggregate_id, partition_key, event_type, payload)
                SELECT id, id, 'case.opened.v1', jsonb_build_object('caseId', id, 'transferId', transfer_id)
                FROM opened""").param(record.value()).update();
    }
}
