package com.pafpl.qc.domain;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Collection;
import java.util.Objects;

/** The arithmetic of the sheets, in one place so the screen, the exports and the dashboard always agree. */
public final class QualityMath {
    private QualityMath() {}

    /** Mean of the values that were entered (blank cells do not count), to 2 decimals; null when none were entered. */
    public static BigDecimal average(Collection<BigDecimal> values) {
        BigDecimal sum = BigDecimal.ZERO;
        int n = 0;
        for (BigDecimal v : values) {
            if (v == null) continue;
            sum = sum.add(v);
            n++;
        }
        return n == 0 ? null : sum.divide(BigDecimal.valueOf(n), 2, RoundingMode.HALF_UP);
    }

    public static boolean hasAny(Collection<BigDecimal> values) {
        return values.stream().anyMatch(Objects::nonNull);
    }
}
