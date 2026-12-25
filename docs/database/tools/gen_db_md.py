"""Writes DATABASE.md (the database design document) from the live schema dumps cols.txt and idx.txt."""
import sys
from collections import defaultdict

sys.path.insert(0, '.')
COLS, IDX, OUT = sys.argv[1], sys.argv[2], sys.argv[3]
import importlib.util
spec = importlib.util.spec_from_file_location('g', 'gen_db_docs.py')

# Reuse the key lists of the diagram generator without running its file output.
src = open('gen_db_docs.py').read().split('# Areas:')[0]
ns = {'__name__': 'x', 'sys': sys}
sys.argv = ['x', COLS, '/dev/null']
exec(src, ns)
cols, PK, FK, UK = ns['cols'], ns['PK'], ns['FK'], ns['UK']

idx = defaultdict(list)
for line in open(IDX):
    t, name, cols_, uniq = line.rstrip('\n').split('|')
    idx[t].append((name, cols_, uniq))

PURPOSE = {
    'organizations': 'A customer company (tenant). Everything else that is business data belongs to one organization. Also holds the standard rice reading times per shift.',
    'units': 'A plant/unit of an organization (e.g. "Unit 1"). Reports, lines and samples belong to a unit.',
    'process_lines': 'A rice mill (RICE, RM-1…) or paraboil dryer line (DRYER, PB-1, IP-4…) of a unit, with its process, default variety and defect column heading.',
    'lookup_items': 'Pick lists of an organization: VARIETY, RICE_PROCESS, DRYER_PROCESS (OPERATOR / SUPERVISOR rows are old and unused).',
    'param_sources': 'Where a rice sample was taken from, per parameter (rice sections 3–4), e.g. "Sorter 1". Switched off, never renamed.',
    'quality_limits': 'Min/max limit per parameter, for a report type (RICE / DRYER), for the whole organization (line_id null) or one line.',
    'users': 'Sign-in accounts. org_id null = DEV_ADMIN / SUPPORT (all organizations). unit_id + all_lines / user_lines = which unit and lines the user works on.',
    'user_lines': 'The chosen lines of a user who does not work on the whole unit (all_lines = false). Join table.',
    'user_sessions': 'One row per signed-in browser/device (token id = jti). Ended on sign-out, idle time-out, password change or switch-off.',
    'screen_rules': 'Screen on/off switches. subject = "ROLE:<role>" or "USER:<id>"; a user rule beats a role rule.',
    'rice_reports': 'One rice analysis sheet: unit + date + shift (DAY / NIGHT). Status is DRAFT until every line with data is submitted. skipped_times = standard times removed from this report.',
    'rice_report_lines': 'One mill on one rice report: variety, yielding and its own state (status, submitted by/at, version for concurrent edits).',
    'rice_readings': 'One reading (time HH:mm) of one mill: the 14 values. sources = JSON of not-mixed sample sources.',
    'dryer_reports': 'One paraboil analysis sheet: unit + date (day and night together).',
    'dryer_report_lines': 'One dryer line on one paraboil report, with its own state (as rice_report_lines).',
    'dryer_readings': 'One batch row of a dryer line: time, variety, batch, values, operator, QC supervisor, remarks.',
    'truck_samples': 'A truck sampled at the gate (collected) and later handed in at the lab. truck_key = letters+digits only, for matching repeats on the same plant day.',
    'activity_log': 'Who changed what and when, with before/after JSON snapshots, used for the Activity screen and rollback. Deliberately has no foreign keys.',
}
AREAS = [
    ('Organization and set-up', ['organizations', 'units', 'process_lines', 'lookup_items', 'param_sources', 'quality_limits']),
    ('Users and access', ['users', 'user_lines', 'user_sessions', 'screen_rules']),
    ('Rice analysis', ['rice_reports', 'rice_report_lines', 'rice_readings']),
    ('Paraboil analysis', ['dryer_reports', 'dryer_report_lines', 'dryer_readings']),
    ('Truck samples', ['truck_samples']),
    ('History', ['activity_log']),
]
assert sorted(sum((t for _, t in AREAS), [])) == sorted(cols)


def keys(t, c):
    out = []
    if c in PK[t]: out.append('PK')
    if (t, c) in FK: out.append('FK → ' + FK[(t, c)][0] + (' (cascade)' if FK[(t, c)][1] else ''))
    if c in UK.get(t, []) and c not in PK[t]: out.append('UK')
    return ', '.join(out)


L = []
w = L.append
w('# Quality Check System — database design')
w('')
w('Generated from the live PostgreSQL schema (database `qc_db`, schema `public`) after Flyway migration **V13**, 25 Dec 2026.')
w('Diagram: [`qc-database.drawio`](qc-database.drawio) (open in draw.io / diagrams.net, every table and foreign key is editable) ·')
w('picture: [`qc-database.svg`](qc-database.svg).')
w('')
w('![ER diagram](qc-database.svg)')
w('')
w('## 1. Summary')
w('')
n_cols = sum(len(v) for v in cols.values())
n_idx = sum(len(v) for v in idx.values())
w(f'| | |\n|---|---|\n| Database | PostgreSQL 17 (tests: H2 in PostgreSQL mode) |\n| Schema changes | Flyway, `backend/src/main/resources/db/migration` V1–V13 (+ `db/demo` V3 sample day) |'
  f'\n| Tables | **{len(cols)}** (+ `flyway_schema_history`, Flyway\'s own) |\n| Columns | {n_cols} |\n| Primary keys | {len(cols)} — every table has one |'
  f'\n| Foreign keys | **{len(FK)}** — every one has an index (V13) |\n| Unique keys | {len(UK)} |\n| Indexes | {n_idx} (incl. primary and unique keys) |')
w('')
w('## 2. Conventions')
w('')
w('- **Primary keys**: `id BIGINT` identity on every table, except `user_lines` (composite `user_id, line_id`).')
w('- **Foreign keys**: named `fk_<table>_<target>`, always to `id`. Indexes `idx_…`, unique keys `uk_…`.')
w('- **Multi-tenant**: business data carries `org_id` directly (units, lookup_items, param_sources, quality_limits, users, truck_samples) or reaches it through `unit_id` (process_lines, reports). Every query filters by organization in the service layer (`ReportSupport`, `OrgContext`).')
w('- **Who/when columns** (`created_by`, `updated_by`, `submitted_by`, `lab_submitted_by`, `collected_by`) hold the **username as text**, not a foreign key, so history stays readable after a user is deleted. Display names are copied next to them where shown (`collected_by_name`).')
w('- **Optimistic locking**: `version` on reports, report lines and truck samples (`@Version`). Pessimistic row locks (`SELECT … FOR UPDATE`) on reports, organizations, users and samples while saving.')
w('- **Readings**: `NUMERIC(6,2)` (0–999.99, 2 decimals); limits `NUMERIC(7,2)`. Times as `VARCHAR(5)` `HH:mm` (24-hour). Timestamps `TIMESTAMP` in plant time (Asia/Kolkata).')
w('- **Enumerations** stored as text: `users.role`, `rice_reports.shift`, statuses (`DRAFT`/`SUBMITTED`), `process_lines.line_type` (`RICE`/`DRYER`), `lookup_items.kind`, `quality_limits.report_type`, `screen_rules.screen`.')
w('- **Soft delete**: units, lines, lookup items, sources and organizations are switched off (`active = false`), not deleted — old reports point to them. Users and reports are really deleted (with an activity snapshot for rollback).')
w('')
w('## 3. Relationships')
w('')
w('| From (many) | Column | To (one) | Required | On delete |')
w('|---|---|---|---|---|')
for (t, c), (ref, ondel) in sorted(FK.items()):
    nn = dict((cc, n) for cc, _, n in cols[t])[c]
    w(f'| `{t}` | `{c}` | `{ref}` | {"yes" if nn else "no (null allowed)"} | {"CASCADE" if ondel else "no action: refused while rows point to it"} |')
w('')
w('Main chains:')
w('')
w('```')
w('organizations ─< units ─< process_lines ─< quality_limits (line limits)')
w('                     ├─< rice_reports  ─< rice_report_lines  ─< rice_readings')
w('                     ├─< dryer_reports ─< dryer_report_lines')
w('                     │                └─< dryer_readings (also → process_lines)')
w('                     └─< truck_samples (also → organizations)')
w('organizations ─< users ─< user_sessions, user_lines >─ process_lines;  users >─ units (assignment)')
w('organizations ─< lookup_items, param_sources, quality_limits (organization-wide limits)')
w('```')
w('')
w('### References without a foreign key (on purpose)')
w('')
w('| Column | Points to | Why no foreign key |')
w('|---|---|---|')
w('| `activity_log.org_id`, `actor_id`, `target_id`, `rollback_of` | organizations, users, any table, activity_log | The log must keep entries for deleted records — that is what rollback restores. `target_id` points to a different table per `target_type`. |')
w('| `screen_rules.subject` | `ROLE:<role>` or `USER:<users.id>` | One column for two kinds of subject. A deleted user\'s rules stay behind (ids are never reused, so they do nothing). |')
w('| `*_by` columns (reports, lines, samples, screen_rules) | users.username | History stays readable after a user is deleted or renamed. |')
w('| `dryer_readings.operator_name`, `qc_supervisor` | users.full_name | The name as it was on the day; checked against the unit\'s accounts when saved. |')
w('| `rice_report_lines.variety_label`, `process_lines.default_variety`, `process_label`, `dryer_readings.variety` | lookup_items.name | Value as written on the sheet; checked against the active list when saved. |')
w('| `rice_readings.sources` (JSON) | param_sources.name | Source names per parameter; sources are never renamed, only switched off. |')
w('')
w('## 4. Tables')
w('')
for area, tables in AREAS:
    w(f'### {area}')
    w('')
    for t in tables:
        w(f'#### `{t}`')
        w('')
        w(PURPOSE[t])
        w('')
        w('| Column | Type | Null | Keys |')
        w('|---|---|---|---|')
        for c, typ, nn in cols[t]:
            w(f'| `{c}` | {typ} | {"" if nn else "yes"} | {keys(t, c)} |')
        w('')
        w('Indexes: ' + '; '.join(f'`{n}` {d}{" unique" if u else ""}' for n, d, u in idx[t]))
        w('')
w('## 5. Review (25 Dec 2026)')
w('')
w('Checked on the live database:')
w('')
w(f'- Every table has a primary key; all {len(FK)} foreign keys reference a primary key and have an index (missing ones added in V13, overlapping ones dropped).')
w('- No orphans: no row points to a missing record through a foreign key; no activity entry or user screen rule points to a missing organization/user.')
w('- Natural keys are enforced by unique keys: one rice report per unit/date/shift, one paraboil report per unit/date, one reading per mill and time, one line row per report and line, unique line code per unit, unique names per organization.')
w('')
w('Points to know (no change made):')
w('')
w('- **Mixed delete rules**: `user_sessions`, `user_lines` and `dryer_report_lines` cascade; `rice_report_lines`, `rice_readings` and `dryer_readings` do not — the app deletes them itself (JPA orphan removal). Works, but a manual `DELETE FROM rice_reports` in SQL fails until the children are deleted.')
w('- `units.org_id`, `lookup_items.org_id` and `quality_limits.org_id` have `DEFAULT 1` (left from V4, when organizations were added). The app always sets them; a hand-written insert without `org_id` would land in organization 1.')
w('- `process_lines.code` is `VARCHAR(20)` but the app allows 8 characters (kept wider for old codes).')
w('- Report lists read reports by date for all organizations and filter in the app; fine with the V13 date index, an `org_id` filter in the query would scale better with many organizations.')
w('- A deleted user\'s `screen_rules` rows (`USER:<id>`) are not removed; harmless, but they pile up.')
w('activity_log` grows forever (open item: retention).')
w('')
w('## 6. Migrations')
w('')
w('| Version | Change |\n|---|---|')
for v, d in [('V1', 'Schema: users, units, process_lines, lookup_items, quality_limits, rice and dryer reports/readings'),
             ('V2', 'Master data: units, lines, varieties, starter limits'), ('V3 (demo)', 'Sample day 11-11-2026'),
             ('V4', 'organizations; org_id on business tables'), ('V5', 'activity_log'), ('V6', 'screen_rules'),
             ('V7', 'user_sessions, users.must_change_password, report version columns'), ('V8', 'truck_samples'),
             ('V9', 'param_sources, rice_readings.sources'), ('V10', 'User unit/line assignment (users.unit_id, all_lines, user_lines); per-line report state (rice_report_lines columns, dryer_report_lines)'),
             ('V11', 'Rice reading times: organizations.rice_day_times / rice_night_times, rice_reports.skipped_times'),
             ('V12', 'Process lists (lookup kinds RICE_PROCESS / DRYER_PROCESS)'), ('V13', 'Index review: report_date, users.org_id, every foreign key; overlapping indexes dropped')]:
    w(f'| {v} | {d} |')
w('')
w('Rules: never edit an applied migration — add the next version; SQL must run on PostgreSQL and H2 (PostgreSQL mode); a new query or foreign key gets its index in the same migration.')
w('')
w('To regenerate this document and the diagram after a schema change, dump the columns and indexes from `psql` and run the generator scripts (see the commit that added this folder).')
open(OUT, 'w').write('\n'.join(L) + '\n')
print('written', len(L), 'lines')
