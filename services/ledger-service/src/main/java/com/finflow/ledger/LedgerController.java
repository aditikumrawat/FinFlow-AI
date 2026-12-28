package com.finflow.ledger;

import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/v1")
class LedgerController {
    record TransferRequest(@NotNull UUID senderWalletId, @NotNull UUID receiverWalletId,
                           @NotNull @Positive @Digits(integer = 15, fraction = 4) BigDecimal amount,
                           @NotBlank String currency, @NotBlank @Size(max = 100) String referenceId) {
        TransferService.Command toCommand() {
            return new TransferService.Command(senderWalletId, receiverWalletId, amount, currency, referenceId);
        }
    }
    record FundingRequest(@NotNull @Positive @Digits(integer = 15, fraction = 4) BigDecimal amount,
                          @NotBlank @Size(max = 100) String referenceId) {}
    record WalletView(UUID id, String currency, String balance, String status) {}

    private final TransferService transfers;
    private final JdbcClient db;

    LedgerController(TransferService transfers, JdbcClient db) {
        this.transfers = transfers;
        this.db = db;
    }

    @PostMapping("/wallets")
    List<WalletView> createWallet(@AuthenticationPrincipal Jwt jwt) {
        db.sql("INSERT INTO wallets (owner_id, currency) VALUES (?, 'INR') ON CONFLICT DO NOTHING")
                .param(user(jwt)).update();
        return myWallets(jwt);
    }

    @GetMapping("/wallets/me")
    List<WalletView> myWallets(@AuthenticationPrincipal Jwt jwt) {
        return db.sql("SELECT id, currency, balance, status FROM wallets WHERE owner_id = ?").param(user(jwt))
                .query((r, n) -> new WalletView(r.getObject(1, UUID.class), r.getString(2),
                        r.getBigDecimal(3).toPlainString(), r.getString(4)))
                .list();
    }

    @PostMapping("/transfers")
    ResponseEntity<Map<String, UUID>> transfer(@AuthenticationPrincipal Jwt jwt,
            @RequestHeader("Idempotency-Key") @NotBlank @Size(max = 128) String key, @Valid @RequestBody TransferRequest body) {
        return respond(transfers.transfer(user(jwt), key, body.toCommand(), false));
    }

    @PostMapping("/admin/wallets/{id}/funding")
    ResponseEntity<Map<String, UUID>> fund(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id,
            @RequestHeader("Idempotency-Key") @NotBlank @Size(max = 128) String key, @Valid @RequestBody FundingRequest body) {
        var command = new TransferService.Command(TransferService.TREASURY, id, body.amount(), "INR", body.referenceId());
        return respond(transfers.transfer(user(jwt), key, command, true));
    }

    record Entry(UUID id, UUID transferId, String type, String amount, String balanceAfter, String createdAt) {}

    /** Newest first. Pass the last entry's id as "before" to get the next page. */
    @GetMapping("/wallets/{id}/entries")
    List<Entry> history(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id,
            @RequestParam(defaultValue = "ffffffff-ffff-ffff-ffff-ffffffffffff") UUID before,
            @RequestParam(defaultValue = "20") @Min(1) @Max(100) int limit) {
        boolean mine = db.sql("SELECT EXISTS (SELECT 1 FROM wallets WHERE id = ? AND owner_id = ?)")
                .params(id, user(jwt)).query(Boolean.class).single();
        // 404 rather than 403, so callers cannot probe which wallet IDs exist.
        if (!mine) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Wallet not found");
        return db.sql("""
                SELECT id, transfer_id, entry_type, amount, balance_after, created_at FROM ledger_entries
                WHERE wallet_id = ? AND id < ? ORDER BY id DESC LIMIT ?""")
                .params(id, before, limit)
                .query((r, n) -> new Entry(r.getObject(1, UUID.class), r.getObject(2, UUID.class), r.getString(3),
                        r.getBigDecimal(4).toPlainString(), r.getBigDecimal(5).toPlainString(),
                        r.getTimestamp(6).toInstant().toString()))
                .list();
    }

    record Report(List<UUID> mismatchedWallets, List<UUID> unbalancedTransfers) {}

    @GetMapping("/admin/reconciliation")
    Report reconcile() {
        var wallets = db.sql("""
                SELECT w.id FROM wallets w LEFT JOIN ledger_entries e ON e.wallet_id = w.id
                GROUP BY w.id HAVING w.balance <>
                  COALESCE(SUM(CASE WHEN e.entry_type = 'CREDIT' THEN e.amount ELSE -e.amount END), 0)""")
                .query(UUID.class).list();
        var unbalanced = db.sql("""
                SELECT t.id FROM transfers t LEFT JOIN ledger_entries e ON e.transfer_id = t.id
                GROUP BY t.id HAVING COUNT(e.id) <> 2
                  OR SUM(CASE WHEN e.entry_type = 'CREDIT' THEN e.amount ELSE -e.amount END) <> 0""")
                .query(UUID.class).list();
        return new Report(wallets, unbalanced);
    }

    private static UUID user(Jwt jwt) {
        return UUID.fromString(jwt.getSubject());
    }

    private static ResponseEntity<Map<String, UUID>> respond(TransferService.Result r) {
        return ResponseEntity.status(r.replayed() ? 200 : 201).body(Map.of("transferId", r.transferId()));
    }
}
