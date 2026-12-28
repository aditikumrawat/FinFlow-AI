package com.finflow.ledger;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
public class TransferService {
    public static final UUID TREASURY = UUID.fromString("00000000-0000-0000-0000-000000000001");

    public record Command(UUID senderWalletId, UUID receiverWalletId, BigDecimal amount,
                          String currency, String referenceId) {}
    public record Result(UUID transferId, boolean replayed) {}
    private record Wallet(UUID id, UUID owner, String currency, BigDecimal balance, String status, String type) {}
    private record Claim(String fingerprint, UUID transferId) {}

    private final JdbcClient db;

    TransferService(JdbcClient db) {
        this.db = db;
    }

    /** Key claim, money movement, ledger and outbox all commit or roll back together. */
    @Transactional
    public Result transfer(UUID userId, String key, Command c, boolean funding) {
        String fingerprint = fingerprint(c);
        // A concurrent request with the same key waits here until the first one finishes.
        int claimed = db.sql("""
                INSERT INTO idempotency_records (user_id, idempotency_key, fingerprint)
                VALUES (?, ?, ?) ON CONFLICT DO NOTHING""")
                .params(userId, key, fingerprint).update();
        if (claimed == 0) {
            Claim old = db.sql("SELECT fingerprint, transfer_id FROM idempotency_records WHERE user_id = ? AND idempotency_key = ?")
                    .params(userId, key)
                    .query((r, n) -> new Claim(r.getString(1), r.getObject(2, UUID.class))).single();
            if (!old.fingerprint().equals(fingerprint)) {
                throw error(HttpStatus.CONFLICT, "Idempotency key reused with a different request");
            }
            return new Result(old.transferId(), true);
        }

        if (c.senderWalletId().equals(c.receiverWalletId())) {
            throw error(HttpStatus.BAD_REQUEST, "Sender and receiver must differ");
        }
        // Lock in ID order and take no wallet lock before this, so A->B and B->A cannot deadlock.
        boolean senderFirst = c.senderWalletId().compareTo(c.receiverWalletId()) < 0;
        Wallet first = lock(senderFirst ? c.senderWalletId() : c.receiverWalletId());
        Wallet second = lock(senderFirst ? c.receiverWalletId() : c.senderWalletId());
        Wallet sender = senderFirst ? first : second;
        Wallet receiver = senderFirst ? second : first;

        if (!funding && !receiver.type().equals("CUSTOMER")) {
            throw error(HttpStatus.BAD_REQUEST, "Cannot send to a system wallet");
        }
        boolean allowed = funding ? sender.id().equals(TREASURY) : sender.owner().equals(userId);
        if (!allowed) throw error(HttpStatus.FORBIDDEN, "Not your wallet");
        if (!sender.status().equals("ACTIVE") || !receiver.status().equals("ACTIVE")) {
            throw error(HttpStatus.CONFLICT, "Wallet is not active");
        }
        if (!sender.currency().equals(c.currency()) || !receiver.currency().equals(c.currency())) {
            throw error(HttpStatus.BAD_REQUEST, "Currency mismatch");
        }
        if (sender.type().equals("CUSTOMER") && sender.balance().compareTo(c.amount()) < 0) {
            throw error(HttpStatus.CONFLICT, "Insufficient balance");
        }

        UUID id = db.sql("""
                INSERT INTO transfers (reference_id, sender_wallet_id, receiver_wallet_id, amount, currency, initiated_by)
                VALUES (?, ?, ?, ?, ?, ?) ON CONFLICT (initiated_by, reference_id) DO NOTHING RETURNING id""")
                .params(c.referenceId(), sender.id(), receiver.id(), c.amount(), c.currency(), userId)
                .query(UUID.class).optional()
                .orElseThrow(() -> error(HttpStatus.CONFLICT, "Reference ID already used"));
        post(id, sender.id(), "DEBIT", c.amount().negate(), c.amount());
        post(id, receiver.id(), "CREDIT", c.amount(), c.amount());
        db.sql("""
                INSERT INTO outbox_events (aggregate_id, partition_key, event_type, payload)
                SELECT id, sender_wallet_id, 'transfer.completed.v1', jsonb_build_object('transferId', id,
                  'senderWalletId', sender_wallet_id, 'receiverWalletId', receiver_wallet_id,
                  'amount', amount::text, 'currency', currency, 'occurredAt', created_at)
                FROM transfers WHERE id = ?""").param(id).update();
        db.sql("UPDATE idempotency_records SET transfer_id = ? WHERE user_id = ? AND idempotency_key = ?")
                .params(id, userId, key).update();
        return new Result(id, false);
    }

    private Wallet lock(UUID id) {
        return db.sql("SELECT id, owner_id, currency, balance, status, account_type FROM wallets WHERE id = ? FOR UPDATE")
                .param(id)
                .query((r, n) -> new Wallet(r.getObject(1, UUID.class), r.getObject(2, UUID.class),
                        r.getString(3), r.getBigDecimal(4), r.getString(5), r.getString(6)))
                .optional().orElseThrow(() -> error(HttpStatus.NOT_FOUND, "Wallet not found"));
    }

    private void post(UUID transferId, UUID walletId, String type, BigDecimal delta, BigDecimal amount) {
        BigDecimal after = db.sql("UPDATE wallets SET balance = balance + ? WHERE id = ? RETURNING balance")
                .params(delta, walletId).query(BigDecimal.class).single();
        db.sql("INSERT INTO ledger_entries (transfer_id, wallet_id, entry_type, amount, balance_after) VALUES (?, ?, ?, ?, ?)")
                .params(transferId, walletId, type, amount, after).update();
    }

    private static ResponseStatusException error(HttpStatus status, String message) {
        return new ResponseStatusException(status, message);
    }

    /** setScale makes 100 and 100.00 the same request. */
    private static String fingerprint(Command c) {
        String raw = String.join("|", c.senderWalletId().toString(), c.receiverWalletId().toString(),
                c.amount().setScale(4).toPlainString(), c.currency(), c.referenceId());
        try {
            return HexFormat.of().formatHex(
                    MessageDigest.getInstance("SHA-256").digest(raw.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
