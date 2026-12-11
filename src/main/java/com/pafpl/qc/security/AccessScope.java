package com.pafpl.qc.security;

import com.pafpl.qc.entity.ProcessLine;

import java.util.Set;

/**
 * What part of the organization a request may see and change. {@code unitId} null: everything (dev admins, support,
 * admins, rollback, and accounts not assigned yet). Otherwise one unit, and in it every line ({@code lineIds} null)
 * or only the listed ones.
 */
public record AccessScope(Long unitId, Set<Long> lineIds) {

    public static final AccessScope ALL = new AccessScope(null, null);

    public boolean all() { return unitId == null; }

    /** Every line of the unit (or of the organization). */
    public boolean wholeUnit() { return lineIds == null; }

    public boolean unit(Long id) { return unitId == null || unitId.equals(id); }

    public boolean line(ProcessLine l) { return line(l.getId(), l.getUnitId()); }

    public boolean line(Long lineId, Long lineUnitId) {
        if (unitId == null) return true;
        return unitId.equals(lineUnitId) && (lineIds == null || lineIds.contains(lineId));
    }
}
