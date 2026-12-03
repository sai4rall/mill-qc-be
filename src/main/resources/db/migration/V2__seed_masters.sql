-- Master data taken from the plant's current Excel sheets. Everything here can be edited in Settings.

INSERT INTO units (name) VALUES ('Unit 1');

INSERT INTO process_lines (unit_id, code, line_type, process_label, default_variety, defect_label, sort_order) VALUES
  ((SELECT id FROM units WHERE name = 'Unit 1'), 'RM-1', 'RICE',  'Boiled', 'B/1010',   NULL,     1),
  ((SELECT id FROM units WHERE name = 'Unit 1'), 'RM-2', 'RICE',  'Boiled', 'B/1010',   NULL,     2),
  ((SELECT id FROM units WHERE name = 'Unit 1'), 'RM-3', 'RICE',  'Raw',    'R/SWARNA', NULL,     3),
  ((SELECT id FROM units WHERE name = 'Unit 1'), 'RM-4', 'RICE',  'Steam',  'ST/KNM',   NULL,     4),
  ((SELECT id FROM units WHERE name = 'Unit 1'), 'PB-1', 'DRYER', 'Paraboiling process', '1010',   'Cracks', 1),
  ((SELECT id FROM units WHERE name = 'Unit 1'), 'PB-2', 'DRYER', 'Paraboiling process', '1010',   'Cracks', 2),
  ((SELECT id FROM units WHERE name = 'Unit 1'), 'IP-4', 'DRYER', 'Steam process',       'SWARNA', 'Chakey', 3),
  ((SELECT id FROM units WHERE name = 'Unit 1'), 'IP-5', 'DRYER', 'Raw process',         'SWARNA', 'Chakey', 4),
  ((SELECT id FROM units WHERE name = 'Unit 1'), 'IP-6', 'DRYER', 'Raw process',         'SWARNA', 'Chakey', 5);

INSERT INTO lookup_items (kind, name) VALUES
  ('VARIETY', '1010'), ('VARIETY', 'SWARNA'), ('VARIETY', 'KNM'),
  ('OPERATOR', 'ABHISHEK'), ('OPERATOR', 'LAL BABU'), ('OPERATOR', 'NITHUNI'), ('OPERATOR', 'NITHESH'),
  ('OPERATOR', 'ROHITH KUMAR'), ('OPERATOR', 'RAJU'), ('OPERATOR', 'SURESH'), ('OPERATOR', 'VENKATARAMA'),
  ('OPERATOR', 'NAVAL'), ('OPERATOR', 'MANIKANTA'),
  ('SUPERVISOR', 'M.PRASAD'), ('SUPERVISOR', 'M.APPARAO');

-- Starter limits (placeholders inferred from the highlighted cells on the sheets — confirm with the QC head).
INSERT INTO quality_limits (report_type, line_id, parameter, min_value, max_value) VALUES
  ('RICE',  NULL, 'mc',          12.00, 14.50),
  ('RICE',  NULL, 'finalBroken', NULL,   8.00),
  ('RICE',  NULL, 'finalDd',     NULL,   3.00),
  ('DRYER', NULL, 'mc',          12.00, 13.50),
  ('DRYER', NULL, 'adm',         NULL,   7.00),
  ('DRYER', (SELECT id FROM process_lines WHERE code = 'PB-1'), 'broken', NULL, 6.50),
  ('DRYER', (SELECT id FROM process_lines WHERE code = 'PB-1'), 'dd',     NULL, 6.00),
  ('DRYER', (SELECT id FROM process_lines WHERE code = 'PB-2'), 'broken', NULL, 6.50),
  ('DRYER', (SELECT id FROM process_lines WHERE code = 'PB-2'), 'dd',     NULL, 6.00);
