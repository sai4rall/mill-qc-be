# Quality Check System — database design

Generated from the live PostgreSQL schema (database `qc_db`, schema `public`) after Flyway migration **V13**, 25 Dec 2026.
Diagram: [`qc-database.drawio`](qc-database.drawio) (open in draw.io / diagrams.net, every table and foreign key is editable) ·
picture: [`qc-database.svg`](qc-database.svg).

![ER diagram](qc-database.svg)

## 1. Summary

| | |
|---|---|
| Database | PostgreSQL 17 (tests: H2 in PostgreSQL mode) |
| Schema changes | Flyway, `backend/src/main/resources/db/migration` V1–V13 (+ `db/demo` V3 sample day) |
| Tables | **18** (+ `flyway_schema_history`, Flyway's own) |
| Columns | 182 |
| Primary keys | 18 — every table has one |
| Foreign keys | **22** — every one has an index (V13) |
| Unique keys | 13 |
| Indexes | 50 (incl. primary and unique keys) |

## 2. Conventions

- **Primary keys**: `id BIGINT` identity on every table, except `user_lines` (composite `user_id, line_id`).
- **Foreign keys**: named `fk_<table>_<target>`, always to `id`. Indexes `idx_…`, unique keys `uk_…`.
- **Multi-tenant**: business data carries `org_id` directly (units, lookup_items, param_sources, quality_limits, users, truck_samples) or reaches it through `unit_id` (process_lines, reports). Every query filters by organization in the service layer (`ReportSupport`, `OrgContext`).
- **Who/when columns** (`created_by`, `updated_by`, `submitted_by`, `lab_submitted_by`, `collected_by`) hold the **username as text**, not a foreign key, so history stays readable after a user is deleted. Display names are copied next to them where shown (`collected_by_name`).
- **Optimistic locking**: `version` on reports, report lines and truck samples (`@Version`). Pessimistic row locks (`SELECT … FOR UPDATE`) on reports, organizations, users and samples while saving.
- **Readings**: `NUMERIC(6,2)` (0–999.99, 2 decimals); limits `NUMERIC(7,2)`. Times as `VARCHAR(5)` `HH:mm` (24-hour). Timestamps `TIMESTAMP` in plant time (Asia/Kolkata).
- **Enumerations** stored as text: `users.role`, `rice_reports.shift`, statuses (`DRAFT`/`SUBMITTED`), `process_lines.line_type` (`RICE`/`DRYER`), `lookup_items.kind`, `quality_limits.report_type`, `screen_rules.screen`.
- **Soft delete**: units, lines, lookup items, sources and organizations are switched off (`active = false`), not deleted — old reports point to them. Users and reports are really deleted (with an activity snapshot for rollback).

## 3. Relationships

| From (many) | Column | To (one) | Required | On delete |
|---|---|---|---|---|
| `dryer_readings` | `line_id` | `process_lines` | yes | no action: refused while rows point to it |
| `dryer_readings` | `report_id` | `dryer_reports` | yes | no action: refused while rows point to it |
| `dryer_report_lines` | `line_id` | `process_lines` | yes | no action: refused while rows point to it |
| `dryer_report_lines` | `report_id` | `dryer_reports` | yes | CASCADE |
| `dryer_reports` | `unit_id` | `units` | yes | no action: refused while rows point to it |
| `lookup_items` | `org_id` | `organizations` | yes | no action: refused while rows point to it |
| `param_sources` | `org_id` | `organizations` | yes | no action: refused while rows point to it |
| `process_lines` | `unit_id` | `units` | yes | no action: refused while rows point to it |
| `quality_limits` | `line_id` | `process_lines` | no (null allowed) | no action: refused while rows point to it |
| `quality_limits` | `org_id` | `organizations` | yes | no action: refused while rows point to it |
| `rice_readings` | `report_line_id` | `rice_report_lines` | yes | no action: refused while rows point to it |
| `rice_report_lines` | `line_id` | `process_lines` | yes | no action: refused while rows point to it |
| `rice_report_lines` | `report_id` | `rice_reports` | yes | no action: refused while rows point to it |
| `rice_reports` | `unit_id` | `units` | yes | no action: refused while rows point to it |
| `truck_samples` | `org_id` | `organizations` | yes | no action: refused while rows point to it |
| `truck_samples` | `unit_id` | `units` | yes | no action: refused while rows point to it |
| `units` | `org_id` | `organizations` | yes | no action: refused while rows point to it |
| `user_lines` | `line_id` | `process_lines` | yes | no action: refused while rows point to it |
| `user_lines` | `user_id` | `users` | yes | CASCADE |
| `user_sessions` | `user_id` | `users` | yes | CASCADE |
| `users` | `org_id` | `organizations` | no (null allowed) | no action: refused while rows point to it |
| `users` | `unit_id` | `units` | no (null allowed) | no action: refused while rows point to it |

Main chains:

```
organizations ─< units ─< process_lines ─< quality_limits (line limits)
                     ├─< rice_reports  ─< rice_report_lines  ─< rice_readings
                     ├─< dryer_reports ─< dryer_report_lines
                     │                └─< dryer_readings (also → process_lines)
                     └─< truck_samples (also → organizations)
organizations ─< users ─< user_sessions, user_lines >─ process_lines;  users >─ units (assignment)
organizations ─< lookup_items, param_sources, quality_limits (organization-wide limits)
```

### References without a foreign key (on purpose)

| Column | Points to | Why no foreign key |
|---|---|---|
| `activity_log.org_id`, `actor_id`, `target_id`, `rollback_of` | organizations, users, any table, activity_log | The log must keep entries for deleted records — that is what rollback restores. `target_id` points to a different table per `target_type`. |
| `screen_rules.subject` | `ROLE:<role>` or `USER:<users.id>` | One column for two kinds of subject. A deleted user's rules stay behind (ids are never reused, so they do nothing). |
| `*_by` columns (reports, lines, samples, screen_rules) | users.username | History stays readable after a user is deleted or renamed. |
| `dryer_readings.operator_name`, `qc_supervisor` | users.full_name | The name as it was on the day; checked against the unit's accounts when saved. |
| `rice_report_lines.variety_label`, `process_lines.default_variety`, `process_label`, `dryer_readings.variety` | lookup_items.name | Value as written on the sheet; checked against the active list when saved. |
| `rice_readings.sources` (JSON) | param_sources.name | Source names per parameter; sources are never renamed, only switched off. |

## 4. Tables

### Organization and set-up

#### `organizations`

A customer company (tenant). Everything else that is business data belongs to one organization. Also holds the standard rice reading times per shift.

| Column | Type | Null | Keys |
|---|---|---|---|
| `id` | bigint |  | PK |
| `name` | varchar(100) |  | UK |
| `active` | boolean |  |  |
| `created_at` | timestamp | yes |  |
| `rice_day_times` | varchar(120) | yes |  |
| `rice_night_times` | varchar(120) | yes |  |

Indexes: `organizations_pkey` (id) unique; `uk_organizations_name` (name) unique

#### `units`

A plant/unit of an organization (e.g. "Unit 1"). Reports, lines and samples belong to a unit.

| Column | Type | Null | Keys |
|---|---|---|---|
| `id` | bigint |  | PK |
| `name` | varchar(50) |  | UK |
| `active` | boolean |  |  |
| `org_id` | bigint |  | FK → organizations, UK |

Indexes: `uk_units_org_name` (org_id, name) unique; `units_pkey` (id) unique

#### `process_lines`

A rice mill (RICE, RM-1…) or paraboil dryer line (DRYER, PB-1, IP-4…) of a unit, with its process, default variety and defect column heading.

| Column | Type | Null | Keys |
|---|---|---|---|
| `id` | bigint |  | PK |
| `unit_id` | bigint |  | FK → units, UK |
| `code` | varchar(20) |  | UK |
| `line_type` | varchar(10) |  |  |
| `process_label` | varchar(50) | yes |  |
| `default_variety` | varchar(30) | yes |  |
| `defect_label` | varchar(20) | yes |  |
| `sort_order` | integer |  |  |
| `active` | boolean |  |  |

Indexes: `process_lines_pkey` (id) unique; `uk_process_lines` (unit_id, code) unique

#### `lookup_items`

Pick lists of an organization: VARIETY, RICE_PROCESS, DRYER_PROCESS (OPERATOR / SUPERVISOR rows are old and unused).

| Column | Type | Null | Keys |
|---|---|---|---|
| `id` | bigint |  | PK |
| `kind` | varchar(20) |  | UK |
| `name` | varchar(100) |  | UK |
| `active` | boolean |  |  |
| `org_id` | bigint |  | FK → organizations, UK |

Indexes: `lookup_items_pkey` (id) unique; `uk_lookup_items_org` (org_id, kind, name) unique

#### `param_sources`

Where a rice sample was taken from, per parameter (rice sections 3–4), e.g. "Sorter 1". Switched off, never renamed.

| Column | Type | Null | Keys |
|---|---|---|---|
| `id` | bigint |  | PK |
| `org_id` | bigint |  | FK → organizations, UK |
| `parameter` | varchar(30) |  | UK |
| `name` | varchar(50) |  | UK |
| `sort_order` | integer |  |  |
| `active` | boolean |  |  |

Indexes: `param_sources_pkey` (id) unique; `uk_param_sources` (org_id, parameter, name) unique

#### `quality_limits`

Min/max limit per parameter, for a report type (RICE / DRYER), for the whole organization (line_id null) or one line.

| Column | Type | Null | Keys |
|---|---|---|---|
| `id` | bigint |  | PK |
| `report_type` | varchar(10) |  |  |
| `line_id` | bigint | yes | FK → process_lines |
| `parameter` | varchar(30) |  |  |
| `min_value` | numeric(7,2) | yes |  |
| `max_value` | numeric(7,2) | yes |  |
| `org_id` | bigint |  | FK → organizations |

Indexes: `idx_quality_limits_line` (line_id); `idx_quality_limits_org` (org_id, report_type); `quality_limits_pkey` (id) unique

### Users and access

#### `users`

Sign-in accounts. org_id null = DEV_ADMIN / SUPPORT (all organizations). unit_id + all_lines / user_lines = which unit and lines the user works on.

| Column | Type | Null | Keys |
|---|---|---|---|
| `id` | bigint |  | PK |
| `username` | varchar(50) |  | UK |
| `password` | varchar(100) |  |  |
| `full_name` | varchar(100) |  |  |
| `role` | varchar(20) |  |  |
| `active` | boolean |  |  |
| `theme` | varchar(20) | yes |  |
| `language` | varchar(5) | yes |  |
| `password_changed_at` | timestamp | yes |  |
| `created_at` | timestamp | yes |  |
| `org_id` | bigint | yes | FK → organizations |
| `must_change_password` | boolean |  |  |
| `unit_id` | bigint | yes | FK → units |
| `all_lines` | boolean |  |  |

Indexes: `idx_users_org` (org_id, username); `idx_users_unit` (unit_id); `uk_users_username` (username) unique; `users_pkey` (id) unique

#### `user_lines`

The chosen lines of a user who does not work on the whole unit (all_lines = false). Join table.

| Column | Type | Null | Keys |
|---|---|---|---|
| `user_id` | bigint |  | PK, FK → users (cascade) |
| `line_id` | bigint |  | PK, FK → process_lines |

Indexes: `idx_user_lines_line` (line_id); `pk_user_lines` (user_id, line_id) unique

#### `user_sessions`

One row per signed-in browser/device (token id = jti). Ended on sign-out, idle time-out, password change or switch-off.

| Column | Type | Null | Keys |
|---|---|---|---|
| `id` | bigint |  | PK |
| `user_id` | bigint |  | FK → users (cascade) |
| `jti` | varchar(64) |  | UK |
| `started_at` | timestamp |  |  |
| `last_seen_at` | timestamp |  |  |
| `ended_at` | timestamp | yes |  |
| `end_reason` | varchar(20) | yes |  |
| `ip` | varchar(45) | yes |  |

Indexes: `idx_user_sessions_idle` (ended_at, last_seen_at); `idx_user_sessions_open` (user_id, ended_at); `uk_user_sessions_jti` (jti) unique; `user_sessions_pkey` (id) unique

#### `screen_rules`

Screen on/off switches. subject = "ROLE:<role>" or "USER:<id>"; a user rule beats a role rule.

| Column | Type | Null | Keys |
|---|---|---|---|
| `id` | bigint |  | PK |
| `subject` | varchar(40) |  | UK |
| `screen` | varchar(30) |  | UK |
| `enabled` | boolean |  |  |
| `updated_by` | varchar(50) | yes |  |
| `updated_at` | timestamp | yes |  |

Indexes: `screen_rules_pkey` (id) unique; `uk_screen_rules` (subject, screen) unique

### Rice analysis

#### `rice_reports`

One rice analysis sheet: unit + date + shift (DAY / NIGHT). Status is DRAFT until every line with data is submitted. skipped_times = standard times removed from this report.

| Column | Type | Null | Keys |
|---|---|---|---|
| `id` | bigint |  | PK |
| `unit_id` | bigint |  | FK → units, UK |
| `report_date` | date |  | UK |
| `shift` | varchar(10) |  | UK |
| `status` | varchar(12) |  |  |
| `out_of_limit_count` | integer |  |  |
| `created_by` | varchar(50) | yes |  |
| `created_at` | timestamp | yes |  |
| `updated_by` | varchar(50) | yes |  |
| `updated_at` | timestamp | yes |  |
| `submitted_by` | varchar(50) | yes |  |
| `submitted_at` | timestamp | yes |  |
| `version` | bigint |  |  |
| `skipped_times` | varchar(120) | yes |  |

Indexes: `idx_rice_reports_date` (report_date); `rice_reports_pkey` (id) unique; `uk_rice_reports` (unit_id, report_date, shift) unique

#### `rice_report_lines`

One mill on one rice report: variety, yielding and its own state (status, submitted by/at, version for concurrent edits).

| Column | Type | Null | Keys |
|---|---|---|---|
| `id` | bigint |  | PK |
| `report_id` | bigint |  | FK → rice_reports, UK |
| `line_id` | bigint |  | FK → process_lines, UK |
| `variety_label` | varchar(30) | yes |  |
| `yielding` | numeric(6,2) | yes |  |
| `status` | varchar(20) |  |  |
| `submitted_by` | varchar(50) | yes |  |
| `submitted_at` | timestamp | yes |  |
| `version` | bigint |  |  |
| `updated_by` | varchar(50) | yes |  |
| `updated_at` | timestamp | yes |  |

Indexes: `idx_rice_report_lines_line` (line_id); `rice_report_lines_pkey` (id) unique; `uk_rice_report_lines` (report_id, line_id) unique

#### `rice_readings`

One reading (time HH:mm) of one mill: the 14 values. sources = JSON of not-mixed sample sources.

| Column | Type | Null | Keys |
|---|---|---|---|
| `id` | bigint |  | PK |
| `report_line_id` | bigint |  | FK → rice_report_lines, UK |
| `reading_time` | varchar(5) |  | UK |
| `brown_rice_broken` | numeric(6,2) | yes |  |
| `vta1_broken` | numeric(6,2) | yes |  |
| `vta2_broken` | numeric(6,2) | yes |  |
| `vta3_broken` | numeric(6,2) | yes |  |
| `silky1_broken` | numeric(6,2) | yes |  |
| `silky1_dd` | numeric(6,2) | yes |  |
| `silky2_broken` | numeric(6,2) | yes |  |
| `silky2_dd` | numeric(6,2) | yes |  |
| `final_broken` | numeric(6,2) | yes |  |
| `final_dd` | numeric(6,2) | yes |  |
| `rejection_white` | numeric(6,2) | yes |  |
| `rejection_paddy` | numeric(6,2) | yes |  |
| `mc` | numeric(6,2) | yes |  |
| `kett` | numeric(6,2) | yes |  |
| `sources` | text | yes |  |

Indexes: `rice_readings_pkey` (id) unique; `uk_rice_readings` (report_line_id, reading_time) unique

### Paraboil analysis

#### `dryer_reports`

One paraboil analysis sheet: unit + date (day and night together).

| Column | Type | Null | Keys |
|---|---|---|---|
| `id` | bigint |  | PK |
| `unit_id` | bigint |  | FK → units, UK |
| `report_date` | date |  | UK |
| `status` | varchar(12) |  |  |
| `out_of_limit_count` | integer |  |  |
| `created_by` | varchar(50) | yes |  |
| `created_at` | timestamp | yes |  |
| `updated_by` | varchar(50) | yes |  |
| `updated_at` | timestamp | yes |  |
| `submitted_by` | varchar(50) | yes |  |
| `submitted_at` | timestamp | yes |  |
| `version` | bigint |  |  |

Indexes: `dryer_reports_pkey` (id) unique; `idx_dryer_reports_date` (report_date); `uk_dryer_reports` (unit_id, report_date) unique

#### `dryer_report_lines`

One dryer line on one paraboil report, with its own state (as rice_report_lines).

| Column | Type | Null | Keys |
|---|---|---|---|
| `id` | bigint |  | PK |
| `report_id` | bigint |  | FK → dryer_reports (cascade), UK |
| `line_id` | bigint |  | FK → process_lines, UK |
| `status` | varchar(20) |  |  |
| `submitted_by` | varchar(50) | yes |  |
| `submitted_at` | timestamp | yes |  |
| `version` | bigint |  |  |
| `updated_by` | varchar(50) | yes |  |
| `updated_at` | timestamp | yes |  |

Indexes: `dryer_report_lines_pkey` (id) unique; `idx_dryer_report_lines_line` (line_id); `uk_dryer_report_lines` (report_id, line_id) unique

#### `dryer_readings`

One batch row of a dryer line: time, variety, batch, values, operator, QC supervisor, remarks.

| Column | Type | Null | Keys |
|---|---|---|---|
| `id` | bigint |  | PK |
| `report_id` | bigint |  | FK → dryer_reports |
| `line_id` | bigint |  | FK → process_lines |
| `s_no` | integer |  |  |
| `reading_time` | varchar(5) | yes |  |
| `variety` | varchar(30) | yes |  |
| `mc` | numeric(6,2) | yes |  |
| `batch_no` | varchar(20) | yes |  |
| `dryers_no` | varchar(20) | yes |  |
| `broken` | numeric(6,2) | yes |  |
| `dd` | numeric(6,2) | yes |  |
| `half_boiled` | numeric(6,2) | yes |  |
| `over_boiled` | numeric(6,2) | yes |  |
| `cracks` | numeric(6,2) | yes |  |
| `batch_hours` | numeric(6,2) | yes |  |
| `silo_no` | varchar(20) | yes |  |
| `operator_name` | varchar(100) | yes |  |
| `qc_supervisor` | varchar(100) | yes |  |
| `remarks` | varchar(200) | yes |  |
| `adm` | numeric(6,2) | yes |  |
| `shade` | numeric(6,2) | yes |  |

Indexes: `dryer_readings_pkey` (id) unique; `idx_dryer_readings` (report_id, line_id, s_no); `idx_dryer_readings_line` (line_id)

### Truck samples

#### `truck_samples`

A truck sampled at the gate (collected) and later handed in at the lab. truck_key = letters+digits only, for matching repeats on the same plant day.

| Column | Type | Null | Keys |
|---|---|---|---|
| `id` | bigint |  | PK |
| `org_id` | bigint |  | FK → organizations |
| `unit_id` | bigint |  | FK → units |
| `sample_date` | date |  |  |
| `truck_number` | varchar(20) |  |  |
| `truck_key` | varchar(20) |  |  |
| `repeat_no` | integer |  |  |
| `collected_by` | varchar(50) |  |  |
| `collected_by_name` | varchar(100) |  |  |
| `collected_at` | timestamp |  |  |
| `lab_submitted_by` | varchar(50) | yes |  |
| `lab_submitted_by_name` | varchar(100) | yes |  |
| `lab_submitted_at` | timestamp | yes |  |
| `version` | bigint |  |  |

Indexes: `idx_truck_samples_truck` (org_id, sample_date, truck_key); `idx_truck_samples_unit` (unit_id); `truck_samples_pkey` (id) unique

### History

#### `activity_log`

Who changed what and when, with before/after JSON snapshots, used for the Activity screen and rollback. Deliberately has no foreign keys.

| Column | Type | Null | Keys |
|---|---|---|---|
| `id` | bigint |  | PK |
| `at` | timestamp |  |  |
| `actor_id` | bigint | yes |  |
| `actor_username` | varchar(50) |  |  |
| `actor_role` | varchar(20) |  |  |
| `org_id` | bigint | yes |  |
| `action` | varchar(30) |  |  |
| `target_type` | varchar(20) |  |  |
| `target_id` | bigint | yes |  |
| `summary` | varchar(300) |  |  |
| `before_json` | text | yes |  |
| `after_json` | text | yes |  |
| `ip` | varchar(45) | yes |  |
| `rolled_back_at` | timestamp | yes |  |
| `rolled_back_by` | varchar(50) | yes |  |
| `rollback_of` | bigint | yes |  |

Indexes: `activity_log_pkey` (id) unique; `idx_activity_actor` (actor_username, at); `idx_activity_at` (at); `idx_activity_org` (org_id, at); `idx_activity_target` (target_type, target_id, at)

## 5. Review (25 Dec 2026)

Checked on the live database:

- Every table has a primary key; all 22 foreign keys reference a primary key and have an index (missing ones added in V13, overlapping ones dropped).
- No orphans: no row points to a missing record through a foreign key; no activity entry or user screen rule points to a missing organization/user.
- Natural keys are enforced by unique keys: one rice report per unit/date/shift, one paraboil report per unit/date, one reading per mill and time, one line row per report and line, unique line code per unit, unique names per organization.

Points to know (no change made):

- **Mixed delete rules**: `user_sessions`, `user_lines` and `dryer_report_lines` cascade; `rice_report_lines`, `rice_readings` and `dryer_readings` do not — the app deletes them itself (JPA orphan removal). Works, but a manual `DELETE FROM rice_reports` in SQL fails until the children are deleted.
- `units.org_id`, `lookup_items.org_id` and `quality_limits.org_id` have `DEFAULT 1` (left from V4, when organizations were added). The app always sets them; a hand-written insert without `org_id` would land in organization 1.
- `process_lines.code` is `VARCHAR(20)` but the app allows 8 characters (kept wider for old codes).
- Report lists read reports by date for all organizations and filter in the app; fine with the V13 date index, an `org_id` filter in the query would scale better with many organizations.
- A deleted user's `screen_rules` rows (`USER:<id>`) are not removed; harmless, but they pile up.
activity_log` grows forever (open item: retention).

## 6. Migrations

| Version | Change |
|---|---|
| V1 | Schema: users, units, process_lines, lookup_items, quality_limits, rice and dryer reports/readings |
| V2 | Master data: units, lines, varieties, starter limits |
| V3 (demo) | Sample day 11-11-2026 |
| V4 | organizations; org_id on business tables |
| V5 | activity_log |
| V6 | screen_rules |
| V7 | user_sessions, users.must_change_password, report version columns |
| V8 | truck_samples |
| V9 | param_sources, rice_readings.sources |
| V10 | User unit/line assignment (users.unit_id, all_lines, user_lines); per-line report state (rice_report_lines columns, dryer_report_lines) |
| V11 | Rice reading times: organizations.rice_day_times / rice_night_times, rice_reports.skipped_times |
| V12 | Process lists (lookup kinds RICE_PROCESS / DRYER_PROCESS) |
| V13 | Index review: report_date, users.org_id, every foreign key; overlapping indexes dropped |

Rules: never edit an applied migration — add the next version; SQL must run on PostgreSQL and H2 (PostgreSQL mode); a new query or foreign key gets its index in the same migration.

To regenerate this document and the diagram after a schema change, dump the columns and indexes from `psql` and run the generator scripts (see the commit that added this folder).
