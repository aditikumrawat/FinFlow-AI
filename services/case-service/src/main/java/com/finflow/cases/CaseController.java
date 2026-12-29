package com.finflow.cases;

import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/v1/cases")
public class CaseController {
    record CaseView(UUID id, UUID transferId, int score, String reasons, String status, String note, UUID decidedBy) {}
    record Decision(@NotNull @Pattern(regexp = "CONFIRMED|DISMISSED") String decision,
                    @NotBlank @Size(max = 1000) String note) {}

    private final JdbcClient db;

    CaseController(JdbcClient db) {
        this.db = db;
    }

    @GetMapping
    List<CaseView> list(@RequestParam(defaultValue = "OPEN") String status) {
        return db.sql("SELECT id, transfer_id, score, reasons, status, note, decided_by FROM cases WHERE status = ? ORDER BY id DESC LIMIT 100")
                .param(status)
                .query((r, n) -> new CaseView(r.getObject(1, UUID.class), r.getObject(2, UUID.class), r.getInt(3),
                        r.getString(4), r.getString(5), r.getString(6), r.getObject(7, UUID.class)))
                .list();
    }

    /** Only an OPEN case can be decided, so two reviewers cannot overwrite each other. */
    @PostMapping("/{id}/decision")
    @Transactional
    public void decide(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id, @Valid @RequestBody Decision body) {
        int updated = db.sql("UPDATE cases SET status = ?, note = ?, decided_by = ?, decided_at = now() WHERE id = ? AND status = 'OPEN'")
                .params(body.decision(), body.note(), UUID.fromString(jwt.getSubject()), id).update();
        if (updated == 0) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Case not found or already decided");
        }
        db.sql("""
                INSERT INTO outbox_events (aggregate_id, partition_key, event_type, payload)
                SELECT id, id, 'case.reviewed.v1', jsonb_build_object('caseId', id, 'transferId', transfer_id, 'decision', status)
                FROM cases WHERE id = ?""").param(id).update();
    }
}
