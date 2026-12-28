package com.finflow.ledger;

import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;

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
            @RequestHeader("Idempotency-Key") String key, @Valid @RequestBody TransferRequest body) {
        return respond(transfers.transfer(user(jwt), key, body.toCommand(), false));
    }

    @PostMapping("/admin/wallets/{id}/funding")
    ResponseEntity<Map<String, UUID>> fund(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id,
            @RequestHeader("Idempotency-Key") String key, @Valid @RequestBody FundingRequest body) {
        var command = new TransferService.Command(TransferService.TREASURY, id, body.amount(), "INR", body.referenceId());
        return respond(transfers.transfer(user(jwt), key, command, true));
    }

    private static UUID user(Jwt jwt) {
        return UUID.fromString(jwt.getSubject());
    }

    private static ResponseEntity<Map<String, UUID>> respond(TransferService.Result r) {
        return ResponseEntity.status(r.replayed() ? 200 : 201).body(Map.of("transferId", r.transferId()));
    }
}
