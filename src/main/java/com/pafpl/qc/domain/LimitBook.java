package com.pafpl.qc.domain;

import com.pafpl.qc.entity.QualityLimit;

import java.math.BigDecimal;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * The limits of one report type, ready for look-up. A limit set for a specific line wins over the one set for all
 * lines. A value exactly on a limit is acceptable.
 */
public final class LimitBook {

    public record Range(BigDecimal min, BigDecimal max) {
        public boolean rejects(BigDecimal value) {
            if (value == null) return false;
            return (min != null && value.compareTo(min) < 0) || (max != null && value.compareTo(max) > 0);
        }
    }

    private final Map<String, Range> byLineAndParam = new HashMap<>();
    private final Map<String, Range> byParam = new HashMap<>();

    public LimitBook(List<QualityLimit> limits) {
        for (QualityLimit l : limits) {
            Range range = new Range(l.getMinValue(), l.getMaxValue());
            if (l.getLineId() == null) byParam.put(l.getParameter(), range);
            else byLineAndParam.put(l.getLineId() + "|" + l.getParameter(), range);
        }
    }

    /** The range that applies to this line and parameter, or null when none is set. */
    public Range find(Long lineId, String parameter) {
        Range own = byLineAndParam.get(lineId + "|" + parameter);
        return own != null ? own : byParam.get(parameter);
    }

    public boolean isOut(Long lineId, String parameter, BigDecimal value) {
        Range range = find(lineId, parameter);
        return range != null && range.rejects(value);
    }
}
