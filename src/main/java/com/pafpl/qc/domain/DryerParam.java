package com.pafpl.qc.domain;

import com.pafpl.qc.entity.DryerReading;

import java.math.BigDecimal;
import java.util.Arrays;
import java.util.Optional;
import java.util.function.BiConsumer;
import java.util.function.Function;

/**
 * The numeric readings of the paddy dryer sheet, in sheet order. {@code averaged} says whether the sheet shows an
 * average for the column (batch hours is the only one it does not).
 */
public enum DryerParam {
    MC("mc", "MC", true, DryerReading::getMc, DryerReading::setMc),
    BROKEN("broken", "Broken", true, DryerReading::getBroken, DryerReading::setBroken),
    DD("dd", "DD", true, DryerReading::getDd, DryerReading::setDd),
    HALF_BOILED("halfBoiled", "Half boiled", true, DryerReading::getHalfBoiled, DryerReading::setHalfBoiled),
    OVER_BOILED("overBoiled", "Over boiled", true, DryerReading::getOverBoiled, DryerReading::setOverBoiled),
    /** Labelled "Chakey" on steam and raw lines (see ProcessLine.defectLabel). */
    CRACKS("cracks", "Cracks", true, DryerReading::getCracks, DryerReading::setCracks),
    BATCH_HOURS("batchHours", "Batch hours", false, DryerReading::getBatchHours, DryerReading::setBatchHours),
    ADM("adm", "ADM", true, DryerReading::getAdm, DryerReading::setAdm),
    SHADE("shade", "Shade", true, DryerReading::getShade, DryerReading::setShade);

    private final String key;
    private final String label;
    private final boolean averaged;
    private final Function<DryerReading, BigDecimal> getter;
    private final BiConsumer<DryerReading, BigDecimal> setter;

    DryerParam(String key, String label, boolean averaged, Function<DryerReading, BigDecimal> getter, BiConsumer<DryerReading, BigDecimal> setter) {
        this.key = key; this.label = label; this.averaged = averaged; this.getter = getter; this.setter = setter;
    }

    public String key() { return key; }
    public String label() { return label; }
    public boolean averaged() { return averaged; }
    public BigDecimal read(DryerReading r) { return getter.apply(r); }
    public void write(DryerReading r, BigDecimal v) { setter.accept(r, v); }

    public static Optional<DryerParam> byKey(String key) {
        return Arrays.stream(values()).filter(p -> p.key.equals(key)).findFirst();
    }
}
