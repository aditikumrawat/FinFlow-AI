package com.finflow.fraud;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;

/** Pure scoring logic, so it can be tested without any infrastructure. */
final class RiskRules {
    static final int FLAG_AT = 50;
    private static final BigDecimal LARGE = new BigDecimal("50000");
    private static final BigDecimal NEW_PAYEE_LARGE = new BigDecimal("10000");

    record Verdict(int score, boolean flagged, List<String> reasons) {
        /** The model can add a flag but never remove one raised by a rule. */
        Verdict withModel(MlClient.Score model) {
            if (model == null || !model.flagged()) return this;
            var all = new ArrayList<>(reasons);
            all.add("ML_MODEL");
            return new Verdict(Math.max(score, (int) Math.round(model.probability() * 100)), true, all);
        }
    }

    static Verdict evaluate(BigDecimal amount, long transfersInLastMinute, boolean newPayee) {
        var reasons = new ArrayList<String>();
        int score = 0;
        if (amount.compareTo(LARGE) >= 0) {
            score += 50;
            reasons.add("LARGE_AMOUNT");
        }
        if (transfersInLastMinute >= 5) {
            score += 50;
            reasons.add("HIGH_VELOCITY");
        }
        if (newPayee && amount.compareTo(NEW_PAYEE_LARGE) >= 0) {
            score += 30;
            reasons.add("NEW_PAYEE_LARGE");
        }
        return new Verdict(Math.min(score, 100), score >= FLAG_AT, reasons);
    }
}
