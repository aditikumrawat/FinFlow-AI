package com.finflow.fraud;

import static org.junit.jupiter.api.Assertions.*;

import java.math.BigDecimal;
import org.junit.jupiter.api.Test;

class MlFallbackTest {
    @Test
    void unreachableModelLeavesRulesInCharge() {
        var score = new MlClient("http://localhost:1").score(new BigDecimal("60000"), 1, false, 12);
        assertTrue(score.isEmpty());
        assertTrue(RiskRules.evaluate(new BigDecimal("60000"), 1, false).withModel(null).flagged());
    }

    @Test
    void modelCanAddAFlag() {
        var verdict = RiskRules.evaluate(new BigDecimal("10"), 1, false).withModel(new MlClient.Score(0.8, true));
        assertTrue(verdict.flagged());
        assertEquals(80, verdict.score());
    }
}
