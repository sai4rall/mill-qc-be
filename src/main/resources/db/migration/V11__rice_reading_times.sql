-- Rice reading times (25 Dec 2026).
-- An organization's standard reading times per shift, as "HH:mm,HH:mm,…" (NULL: the built-in 09:00 … 18:00 and
-- 21:00 … 06:00). A report can leave some of them out ("no 15:00 reading today"): rice_reports.skipped_times.
ALTER TABLE organizations ADD COLUMN rice_day_times VARCHAR(120);
ALTER TABLE organizations ADD COLUMN rice_night_times VARCHAR(120);
ALTER TABLE rice_reports ADD COLUMN skipped_times VARCHAR(120);
