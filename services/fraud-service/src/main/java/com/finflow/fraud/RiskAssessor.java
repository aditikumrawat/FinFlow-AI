package com.finflow.fraud;

import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.util.UUID;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataAccessException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

@Component
class RiskAssessor {
    static final UUID TREASURY = UUID.fromString("00000000-0000-0000-0000-000000000001");

    record Transfer(UUID id, UUID sender, UUID receiver, BigDecimal amount, Instant at) {}

    private final JdbcClient db;
    private final StringRedisTemplate redis;

    private final MlClient ml;

    RiskAssessor(JdbcClient db, StringRedisTemplate redis, MlClient ml) {
        this.ml = ml;
        this.db = db;
        this.redis = redis;
    }

    /** Runs inside the listener's transaction: assessment and outbox row commit together. */
    void assess(Transfer t) {
        if (t.sender().equals(TREASURY)) return; // funding is not customer behaviour
        boolean newPayee = db.sql("""
                SELECT NOT EXISTS (SELECT 1 FROM transfer_history
                WHERE sender_wallet_id = ? AND receiver_wallet_id = ? AND transfer_id <> ?)""")
                .params(t.sender(), t.receiver(), t.id()).query(Boolean.class).single();
        long velocity = velocity(t);
        var rules = RiskRules.evaluate(t.amount(), velocity, newPayee);
        var model = ml.score(t.amount(), velocity, newPayee, t.at().atZone(ZoneId.of("Asia/Kolkata")).getHour());
        var v = rules.withModel(model.orElse(null));
        db.sql("INSERT INTO risk_assessments (transfer_id, sender_wallet_id, score, flagged, reasons, ml_probability) VALUES (?, ?, ?, ?, ?, CAST(? AS double precision))")
                .params(t.id(), t.sender(), v.score(), v.flagged(), String.join(",", v.reasons()),
                        model.map(MlClient.Score::probability).orElse(null)).update();
        db.sql("""
                INSERT INTO outbox_events (aggregate_id, partition_key, event_type, payload)
                SELECT transfer_id, transfer_id, 'risk.assessed.v1', jsonb_build_object('transferId', transfer_id,
                  'senderWalletId', sender_wallet_id, 'score', score, 'flagged', flagged, 'reasons', reasons)
                FROM risk_assessments WHERE transfer_id = ?""").param(t.id()).update();
    }

    /** A sorted set keyed by transfer ID, so a redelivered event is never counted twice. */
    private long velocity(Transfer t) {
        long now = t.at().toEpochMilli();
        try {
            String key = "velocity:" + t.sender();
            redis.opsForZSet().add(key, t.id().toString(), now);
            redis.expire(key, Duration.ofHours(1));
            return redis.opsForZSet().count(key, now - 60_000, now);
        } catch (DataAccessException e) {
            LoggerFactory.getLogger(getClass()).warn("Redis unavailable, counting in PostgreSQL: {}", e.getMessage());
            return db.sql("SELECT count(*) FROM transfer_history WHERE sender_wallet_id = ? AND occurred_at BETWEEN ? AND ?")
                    .params(t.sender(), Timestamp.from(t.at().minusSeconds(60)), Timestamp.from(t.at()))
                    .query(Long.class).single();
        }
    }
}
