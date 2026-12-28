package com.finflow.fraud;

import static org.junit.jupiter.api.Assertions.*;

import java.math.BigDecimal;
import org.junit.jupiter.api.Test;

class RiskRulesTest {
    @Test
    void ordinaryTransferIsNotFlagged() {
        var v = RiskRules.evaluate(new BigDecimal("100"), 1, true);
        assertFalse(v.flagged());
        assertEquals(0, v.score());
    }

    @Test
    void largeAmountOrBurstIsFlagged() {
        assertTrue(RiskRules.evaluate(new BigDecimal("50000"), 1, false).flagged());
        assertTrue(RiskRules.evaluate(new BigDecimal("10"), 5, false).flagged());
    }

    @Test
    void newPayeeAloneIsNotEnough() {
        assertFalse(RiskRules.evaluate(new BigDecimal("10000"), 1, true).flagged());
    }
}
