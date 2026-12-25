"""Builds the database design diagram (draw.io + SVG) from the live schema dump (cols.txt) and the key list below."""
import html
import sys
from collections import defaultdict

COLS, OUT = sys.argv[1], sys.argv[2]

cols = defaultdict(list)
for line in open(COLS):
    t, c, typ, null, default = (line.rstrip('\n').split('|') + [''] * 5)[:5]
    cols[t].append((c, typ, null == 'NO'))

PK = {t: ['id'] for t in cols}
PK['user_lines'] = ['user_id', 'line_id']
# (table, column) -> (referenced table, on delete)
FK = {
    ('users', 'org_id'): ('organizations', ''), ('users', 'unit_id'): ('units', ''),
    ('units', 'org_id'): ('organizations', ''), ('process_lines', 'unit_id'): ('units', ''),
    ('lookup_items', 'org_id'): ('organizations', ''), ('quality_limits', 'org_id'): ('organizations', ''),
    ('quality_limits', 'line_id'): ('process_lines', ''), ('param_sources', 'org_id'): ('organizations', ''),
    ('rice_reports', 'unit_id'): ('units', ''), ('rice_report_lines', 'report_id'): ('rice_reports', ''),
    ('rice_report_lines', 'line_id'): ('process_lines', ''), ('rice_readings', 'report_line_id'): ('rice_report_lines', ''),
    ('dryer_reports', 'unit_id'): ('units', ''), ('dryer_report_lines', 'report_id'): ('dryer_reports', 'CASCADE'),
    ('dryer_report_lines', 'line_id'): ('process_lines', ''), ('dryer_readings', 'report_id'): ('dryer_reports', ''),
    ('dryer_readings', 'line_id'): ('process_lines', ''), ('truck_samples', 'org_id'): ('organizations', ''),
    ('truck_samples', 'unit_id'): ('units', ''), ('user_sessions', 'user_id'): ('users', 'CASCADE'),
    ('user_lines', 'user_id'): ('users', 'CASCADE'), ('user_lines', 'line_id'): ('process_lines', ''),
}
UK = {
    'users': ['username'], 'units': ['org_id', 'name'], 'process_lines': ['unit_id', 'code'],
    'lookup_items': ['org_id', 'kind', 'name'], 'rice_reports': ['unit_id', 'report_date', 'shift'],
    'rice_report_lines': ['report_id', 'line_id'], 'rice_readings': ['report_line_id', 'reading_time'],
    'dryer_reports': ['unit_id', 'report_date'], 'organizations': ['name'], 'screen_rules': ['subject', 'screen'],
    'user_sessions': ['jti'], 'param_sources': ['org_id', 'parameter', 'name'], 'dryer_report_lines': ['report_id', 'line_id'],
}

# Areas: fill / header colours (header, body) and the tables of each, by column of the drawing.
AREA = {
    'org': ('#1f6f3f', '#e8f3ec', 'Organization and set-up'),
    'user': ('#2f5c8a', '#e8eff7', 'Users and access'),
    'rice': ('#8a5a16', '#f8efe0', 'Rice analysis'),
    'dryer': ('#8a3b2e', '#f7e7e3', 'Paraboil analysis'),
    'sample': ('#5b4a8a', '#eeeaf7', 'Truck samples'),
    'log': ('#555555', '#efefef', 'History'),
}
LAYOUT = [  # (x, [(table, area), ...]) stacked from the top
    (40, [('organizations', 'org'), ('units', 'org'), ('lookup_items', 'org'), ('param_sources', 'org')]),
    (420, [('users', 'user'), ('user_lines', 'user'), ('user_sessions', 'user'), ('screen_rules', 'user')]),
    (800, [('process_lines', 'org'), ('quality_limits', 'org'), ('truck_samples', 'sample'), ('activity_log', 'log')]),
    (1180, [('rice_reports', 'rice'), ('rice_report_lines', 'rice'), ('rice_readings', 'rice')]),
    (1560, [('dryer_reports', 'dryer'), ('dryer_report_lines', 'dryer'), ('dryer_readings', 'dryer')]),
]
W, HEAD, ROW, GAP, TOP = 320, 30, 20, 40, 90

pos = {}
for x, tables in LAYOUT:
    y = TOP
    for t, area in tables:
        h = HEAD + ROW * len(cols[t])
        pos[t] = (x, y, h, area)
        y += h + GAP
assert set(pos) == set(cols), set(cols) ^ set(pos)


def tag(t, c):
    out = []
    if c in PK[t]: out.append('PK')
    if (t, c) in FK: out.append('FK')
    if c in UK.get(t, []) and c not in PK[t]: out.append('UK')
    return ','.join(out)


# ------------------------------------------------------------------ draw.io
cells = ['<mxCell id="0"/>', '<mxCell id="1" parent="0"/>']
e = html.escape
title_style = 'text;html=1;fontSize=22;fontStyle=1;align=left;verticalAlign=middle;fontFamily=Inter;'
cells.append(f'<mxCell id="title" value="Quality Check System · database (PostgreSQL 17, Flyway V1–V13)" style="{title_style}" vertex="1" parent="1"><mxGeometry x="40" y="20" width="900" height="40" as="geometry"/></mxCell>')
lx = 1000
for i, (k, (head, body, label)) in enumerate(AREA.items()):
    cells.append(f'<mxCell id="legend-{k}" value="{e(label)}" style="rounded=1;whiteSpace=wrap;html=1;fillColor={body};strokeColor={head};fontColor={head};fontStyle=1;fontSize=11;" vertex="1" parent="1"><mxGeometry x="{lx + i * 150}" y="25" width="140" height="28" as="geometry"/></mxCell>')
for t, (x, y, h, area) in pos.items():
    head, body, _ = AREA[area]
    style = (f'swimlane;fontStyle=1;childLayout=stackLayout;horizontal=1;startSize={HEAD};horizontalStack=0;resizeParent=1;'
             f'resizeParentMax=0;resizeLast=0;collapsible=1;marginBottom=0;html=1;rounded=1;arcSize=4;fillColor={head};'
             f'fontColor=#ffffff;strokeColor={head};swimlaneFillColor={body};fontSize=13;fontFamily=Inter;')
    cells.append(f'<mxCell id="t-{t}" value="{t}" style="{style}" vertex="1" parent="1"><mxGeometry x="{x}" y="{y}" width="{W}" height="{h}" as="geometry"/></mxCell>')
    for i, (c, typ, nn) in enumerate(cols[t]):
        k = tag(t, c)
        bold = 'fontStyle=1;' if 'PK' in k else ''
        colour = 'fontColor=#1f4e8a;' if 'FK' in k and 'PK' not in k else ''
        label = f'{k + "  " if k else ""}{c}  :  {typ}{"" if nn else "  (null)"}'
        cs = (f'text;strokeColor=none;fillColor=none;align=left;verticalAlign=middle;spacingLeft=8;spacingRight=4;overflow=hidden;'
              f'rotatable=0;points=[[0,0.5],[1,0.5]];portConstraint=eastwest;html=1;fontSize=11;fontFamily=Inter;{bold}{colour}')
        cells.append(f'<mxCell id="c-{t}-{c}" value="{e(label)}" style="{cs}" vertex="1" parent="t-{t}"><mxGeometry y="{HEAD + i * ROW}" width="{W}" height="{ROW}" as="geometry"/></mxCell>')
for (t, c), (ref, ondel) in FK.items():
    nullable = not dict((cc, nn) for cc, _, nn in cols[t])[c]
    start = 'ERzeroToOne' if nullable else 'ERmandOne'
    es = (f'edgeStyle=entityRelationEdgeStyle;fontSize=10;html=1;endArrow={start};startArrow=ERmany;endFill=0;startFill=0;'
          f'strokeColor=#6b6b6b;rounded=1;')
    label = 'ON DELETE CASCADE' if ondel else ''
    cells.append(f'<mxCell id="fk-{t}-{c}" value="{label}" style="{es}" edge="1" parent="1" source="c-{t}-{c}" target="c-{ref}-id"><mxGeometry relative="1" as="geometry"/></mxCell>')
drawio = ('<mxfile host="app.diagrams.net" agent="qc-db-docs"><diagram id="erd" name="ER diagram">'
          '<mxGraphModel dx="1600" dy="1000" grid="1" gridSize="10" guides="1" tooltips="1" connect="1" arrows="1" fold="1" page="0" pageScale="1" math="0" shadow="0">'
          '<root>' + ''.join(cells) + '</root></mxGraphModel></diagram></mxfile>')
open(f'{OUT}/qc-database.drawio', 'w').write(drawio)

# ------------------------------------------------------------------ SVG (same layout, for the document)
maxy = max(y + h for x, y, h, a in pos.values()) + 40
width = max(x for x, *_ in pos.values()) + W + 40
s = [f'<svg xmlns="http://www.w3.org/2000/svg" width="{width}" height="{maxy}" viewBox="0 0 {width} {maxy}" font-family="Inter, Helvetica, Arial, sans-serif">',
     '<rect width="100%" height="100%" fill="#ffffff"/>',
     '<text x="40" y="48" font-size="22" font-weight="700" fill="#222">Quality Check System · database (PostgreSQL 17, Flyway V1–V13)</text>']
for i, (k, (head, body, label)) in enumerate(AREA.items()):
    x = lx + i * 150
    s.append(f'<rect x="{x}" y="25" width="140" height="28" rx="6" fill="{body}" stroke="{head}"/><text x="{x + 70}" y="43" font-size="11" font-weight="700" fill="{head}" text-anchor="middle">{e(label)}</text>')


def row_y(t, c):
    x, y, h, a = pos[t]
    i = [cc for cc, *_ in cols[t]].index(c)
    return y + HEAD + i * ROW + ROW / 2


# Connectors first, so the tables draw over them: leave the FK row sideways, run in the gap between columns.
lanes = defaultdict(int)
for (t, c), (ref, ondel) in FK.items():
    sx, _, _, _ = pos[t]
    tx, _, _, _ = pos[ref]
    y1, y2 = row_y(t, c), row_y(ref, 'id')
    if tx > sx:   a, b = sx + W, tx            # target to the right
    elif tx < sx: a, b = sx, tx + W            # target to the left
    else:         a, b = sx, tx                # same column: loop on the left
    gap_x = (a + b) / 2 if tx != sx else sx - 14
    key = round(gap_x)
    offset = (lanes[key] - 3) * 5
    lanes[key] += 1
    mx = gap_x + offset
    colour = '#1f4e8a' if ondel else '#7a7a7a'
    s.append(f'<path d="M{a},{y1} H{mx} V{y2} H{b}" fill="none" stroke="{colour}" stroke-width="1.3"/>')
    # crow's foot (many) at the FK side, bar (one) at the referenced side
    d = 1 if mx > a else -1
    s.append(f'<path d="M{a + d * 10},{y1} L{a},{y1 - 6} M{a + d * 10},{y1} L{a},{y1 + 6}" stroke="{colour}" stroke-width="1.3" fill="none"/>')
    d2 = 1 if mx > b else -1
    s.append(f'<path d="M{b + d2 * 8},{y2 - 6} V{y2 + 6}" stroke="{colour}" stroke-width="1.5"/>')
for t, (x, y, h, area) in pos.items():
    head, body, _ = AREA[area]
    s.append(f'<rect x="{x}" y="{y}" width="{W}" height="{h}" rx="6" fill="{body}" stroke="{head}" stroke-width="1.5"/>')
    s.append(f'<path d="M{x},{y + HEAD} V{y + 6} Q{x},{y} {x + 6},{y} H{x + W - 6} Q{x + W},{y} {x + W},{y + 6} V{y + HEAD} Z" fill="{head}"/>')
    s.append(f'<text x="{x + W / 2}" y="{y + 20}" font-size="13" font-weight="700" fill="#fff" text-anchor="middle">{t}</text>')
    for i, (c, typ, nn) in enumerate(cols[t]):
        k = tag(t, c)
        ry = y + HEAD + i * ROW
        if i: s.append(f'<line x1="{x}" y1="{ry}" x2="{x + W}" y2="{ry}" stroke="#ffffff" stroke-width="1"/>')
        weight = ' font-weight="700"' if 'PK' in k else ''
        fill = '#1f4e8a' if 'FK' in k and 'PK' not in k else '#222'
        s.append(f'<text x="{x + 8}" y="{ry + 14}" font-size="11" fill="#666">{k}</text>')
        s.append(f'<text x="{x + 52}" y="{ry + 14}" font-size="11" fill="{fill}"{weight}>{e(c)}</text>')
        s.append(f'<text x="{x + W - 8}" y="{ry + 14}" font-size="10.5" fill="#777" text-anchor="end">{e(typ)}{"" if nn else " ?"}</text>')
s.append('</svg>')
open(f'{OUT}/qc-database.svg', 'w').write('\n'.join(s))
print('tables', len(pos), 'columns', sum(len(v) for v in cols.values()), 'fks', len(FK))
