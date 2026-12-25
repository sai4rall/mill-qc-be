-- Index review (25 Dec 2026): an index for every query the app runs and for every foreign key; overlapping ones dropped.

-- Report lists, the dashboard and the PDF/Excel lists read reports by date range (then by unit): the unique keys start
-- with unit_id, so they cannot serve a date range on their own.
CREATE INDEX IF NOT EXISTS idx_rice_reports_date ON rice_reports (report_date);
CREATE INDEX IF NOT EXISTS idx_dryer_reports_date ON dryer_reports (report_date);

-- Users of an organization (Settings → Users, the paraboil operator / QC supervisor lists on every batch save).
CREATE INDEX IF NOT EXISTS idx_users_org ON users (org_id, username);

-- Rollback: the newest change of one record, newest first.
DROP INDEX IF EXISTS idx_activity_target;
CREATE INDEX IF NOT EXISTS idx_activity_target ON activity_log (target_type, target_id, at);

-- Foreign keys without an index of their own (a check on every delete or key change of the row they point at, and
-- the per-line / per-unit lookups).
CREATE INDEX IF NOT EXISTS idx_users_unit ON users (unit_id);
CREATE INDEX IF NOT EXISTS idx_user_lines_line ON user_lines (line_id);
CREATE INDEX IF NOT EXISTS idx_rice_report_lines_line ON rice_report_lines (line_id);
CREATE INDEX IF NOT EXISTS idx_dryer_report_lines_line ON dryer_report_lines (line_id);
CREATE INDEX IF NOT EXISTS idx_dryer_readings_line ON dryer_readings (line_id);
CREATE INDEX IF NOT EXISTS idx_truck_samples_unit ON truck_samples (unit_id);
CREATE INDEX IF NOT EXISTS idx_quality_limits_line ON quality_limits (line_id);

-- Overlapping: each is the leading part of another index on the same table, or serves no query.
DROP INDEX IF EXISTS idx_param_sources_org;    -- uk_param_sources (org_id, parameter, name)
DROP INDEX IF EXISTS idx_truck_samples_day;    -- idx_truck_samples_truck (org_id, sample_date, truck_key)
DROP INDEX IF EXISTS idx_quality_limits;       -- limits are read by organization: idx_quality_limits_org
