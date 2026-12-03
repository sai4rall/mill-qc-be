package com.pafpl.qc.domain;

import com.pafpl.qc.domain.Enums.ReportType;
import com.pafpl.qc.entity.QualityLimit;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.Arrays;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class QualityRulesTest {

    private static BigDecimal n(String v) { return v == null ? null : new BigDecimal(v); }

    @Test
    void averageIgnoresBlanksAndRoundsHalfUpToTwoDecimals() {
        assertThat(QualityMath.average(Arrays.asList(n("14.00"), n("13.90"), n("13.90"), n("14.10")))).isEqualByComparingTo("13.98"); // 13.975
        assertThat(QualityMath.average(Arrays.asList(null, null, null, n("7.30")))).isEqualByComparingTo("7.30");
        assertThat(QualityMath.average(Arrays.asList(null, null))).isNull();
        assertThat(QualityMath.average(List.of())).isNull();
    }

    private static QualityLimit limit(Long lineId, String param, String min, String max) {
        QualityLimit l = new QualityLimit();
        l.setReportType(ReportType.DRYER);
        l.setLineId(lineId);
        l.setParameter(param);
        l.setMinValue(n(min));
        l.setMaxValue(n(max));
        return l;
    }

    @Test
    void aLineItsOwnLimitWinsAndValuesOnTheLimitAreAcceptable() {
        LimitBook book = new LimitBook(List.of(limit(null, "broken", null, "10"), limit(7L, "broken", null, "6.5"), limit(null, "mc", "12", "13.5")));
        assertThat(book.isOut(7L, "broken", n("6.5"))).isFalse();
        assertThat(book.isOut(7L, "broken", n("6.51"))).isTrue();
        assertThat(book.isOut(8L, "broken", n("9"))).isFalse();   // other lines use the general limit
        assertThat(book.isOut(8L, "broken", n("10.5"))).isTrue();
        assertThat(book.isOut(8L, "mc", n("11.9"))).isTrue();     // below the minimum
        assertThat(book.isOut(8L, "mc", n("12"))).isFalse();
        assertThat(book.isOut(8L, "mc", null)).isFalse();         // blank is never flagged
        assertThat(book.isOut(8L, "dd", n("99"))).isFalse();      // no limit set
    }

    @Test
    void parametersKeepTheSheetOrderAndUniqueKeys() {
        assertThat(Arrays.stream(RiceParam.values()).map(RiceParam::key)).doesNotHaveDuplicates().hasSize(14)
                .startsWith("brownRiceBroken", "vta1Broken").endsWith("mc", "kett");
        assertThat(Arrays.stream(DryerParam.values()).filter(DryerParam::averaged).map(DryerParam::key))
                .containsExactly("mc", "broken", "dd", "halfBoiled", "overBoiled", "cracks", "adm", "shade");
        assertThat(RiceParam.byKey("finalBroken")).contains(RiceParam.FINAL_BROKEN);
        assertThat(DryerParam.byKey("nope")).isEmpty();
    }
}
