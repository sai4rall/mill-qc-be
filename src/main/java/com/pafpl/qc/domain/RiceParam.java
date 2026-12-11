package com.pafpl.qc.domain;

import com.pafpl.qc.entity.RiceReading;

import java.math.BigDecimal;
import java.util.Arrays;
import java.util.Optional;
import java.util.function.BiConsumer;
import java.util.function.Function;

/**
 * The readings of the rice analysis sheet, in sheet order. The key is what the API and the limits table use;
 * {@code group} is the merged heading above the column on the sheet (null for a column that stands alone).
 */
public enum RiceParam {
    BROWN_RICE_BROKEN("brownRiceBroken", null, "Brown rice broken", RiceReading::getBrownRiceBroken, RiceReading::setBrownRiceBroken),
    VTA1_BROKEN("vta1Broken", null, "VTA 1st pass broken", RiceReading::getVta1Broken, RiceReading::setVta1Broken),
    VTA2_BROKEN("vta2Broken", null, "VTA 2nd pass broken", RiceReading::getVta2Broken, RiceReading::setVta2Broken),
    VTA3_BROKEN("vta3Broken", null, "VTA 3rd pass broken", RiceReading::getVta3Broken, RiceReading::setVta3Broken),
    SILKY1_BROKEN("silky1Broken", "Silky 1st pass", "Broken", RiceReading::getSilky1Broken, RiceReading::setSilky1Broken),
    SILKY1_DD("silky1Dd", "Silky 1st pass", "DD", RiceReading::getSilky1Dd, RiceReading::setSilky1Dd),
    SILKY2_BROKEN("silky2Broken", "Silky 2nd pass", "Broken", RiceReading::getSilky2Broken, RiceReading::setSilky2Broken),
    SILKY2_DD("silky2Dd", "Silky 2nd pass", "DD", RiceReading::getSilky2Dd, RiceReading::setSilky2Dd),
    FINAL_BROKEN("finalBroken", "Final", "Broken", RiceReading::getFinalBroken, RiceReading::setFinalBroken),
    FINAL_DD("finalDd", "Final", "DD", RiceReading::getFinalDd, RiceReading::setFinalDd),
    REJECTION_WHITE("rejectionWhite", "Rejection / DD", "White", RiceReading::getRejectionWhite, RiceReading::setRejectionWhite),
    REJECTION_PADDY("rejectionPaddy", "Rejection / DD", "Paddy", RiceReading::getRejectionPaddy, RiceReading::setRejectionPaddy),
    MC("mc", null, "MC", RiceReading::getMc, RiceReading::setMc),
    KETT("kett", null, "Kett", RiceReading::getKett, RiceReading::setKett);

    private final String key;
    private final String group;
    private final String label;
    private final Function<RiceReading, BigDecimal> getter;
    private final BiConsumer<RiceReading, BigDecimal> setter;

    RiceParam(String key, String group, String label, Function<RiceReading, BigDecimal> getter, BiConsumer<RiceReading, BigDecimal> setter) {
        this.key = key; this.group = group; this.label = label; this.getter = getter; this.setter = setter;
    }

    public String key() { return key; }
    public String group() { return group; }
    public String label() { return label; }
    public BigDecimal read(RiceReading r) { return getter.apply(r); }
    public void write(RiceReading r, BigDecimal v) { setter.accept(r, v); }

    /** Sections 3 and 4 of the entry screen (broken rice, silky, final, rejection): their sample sources are recorded. */
    public boolean sourced() { return ordinal() <= REJECTION_PADDY.ordinal(); }

    public static Optional<RiceParam> byKey(String key) {
        return Arrays.stream(values()).filter(p -> p.key.equals(key)).findFirst();
    }
}
