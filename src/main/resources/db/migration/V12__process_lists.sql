-- Process lists (25 Dec 2026): a line's process is now picked from a list kept by support / the dev admin, one list for
-- rice mills (RICE_PROCESS) and one for dryer lines (DRYER_PROCESS). Start each organization's lists with the processes
-- its lines already use.
INSERT INTO lookup_items (org_id, kind, name, active)
SELECT DISTINCT u.org_id, CASE WHEN p.line_type = 'RICE' THEN 'RICE_PROCESS' ELSE 'DRYER_PROCESS' END, p.process_label, TRUE
FROM process_lines p JOIN units u ON u.id = p.unit_id
WHERE p.process_label IS NOT NULL AND TRIM(p.process_label) <> '';
