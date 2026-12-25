package com.pafpl.qc.service;

import com.pafpl.qc.domain.DryerParam;
import com.pafpl.qc.domain.Enums.ReportType;
import com.pafpl.qc.domain.LimitBook;
import com.pafpl.qc.domain.RiceParam;
import com.pafpl.qc.dto.ReportDtos.*;
import org.apache.poi.ss.usermodel.*;
import org.apache.poi.ss.util.CellRangeAddress;
import org.apache.poi.ss.util.RegionUtil;
import org.apache.poi.xssf.usermodel.XSSFCellStyle;
import org.apache.poi.xssf.usermodel.XSSFColor;
import org.apache.poi.xssf.usermodel.XSSFFont;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.springframework.stereotype.Service;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.math.BigDecimal;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Builds the two reports as Excel workbooks laid out like the plant's own sheets (same sections, column order and
 * average rows), with out-of-limit readings filled dark red (white figures), as in the approved design.
 */
@Service
public class ExcelExportService {

    /** Title line of the sheet: the organization's name in capitals, "Pvt. Ltd." written out as on the paper sheets. */
    static String companyTitle(String orgName) {
        return orgName.toUpperCase(Locale.ENGLISH).replace("PVT. LTD.", "PRIVATE LIMITED").replace("PVT LTD", "PRIVATE LIMITED");
    }
    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("dd-MM-yyyy");
    private static final DateTimeFormatter TIME_12H = DateTimeFormatter.ofPattern("hh:mm a", Locale.ENGLISH);

    private final ReportSupport support;
    private final com.pafpl.qc.repository.OrganizationRepository orgs;
    private final com.pafpl.qc.repository.ParamSourceRepository sources;

    public ExcelExportService(ReportSupport support, com.pafpl.qc.repository.OrganizationRepository orgs,
                              com.pafpl.qc.repository.ParamSourceRepository sources) {
        this.support = support;
        this.orgs = orgs;
        this.sources = sources;
    }

    private String company() {
        return companyTitle(orgs.findById(support.orgId()).map(o -> o.getName()).orElse(""));
    }

    /** Fonts, fills and borders used by both sheets. */
    private static final class Styles {
        final XSSFCellStyle title, subtitle, head, section, text, textBold, num, numFlag, avg, avgLabel, numSource, sourceLabel, sourceMixed, sourceNotMixed;

        Styles(XSSFWorkbook wb, String headHex, String sectionHex) {
            title = style(wb, 14, true, "1F7A55", "FFFFFF", HorizontalAlignment.CENTER, null);
            subtitle = style(wb, 12, true, sectionHex, "1C2420", HorizontalAlignment.CENTER, null);
            head = style(wb, 10, true, headHex, "1C2420", HorizontalAlignment.CENTER, null);
            head.setWrapText(true);
            section = style(wb, 11, true, sectionHex, "1C2420", HorizontalAlignment.CENTER, null);
            text = style(wb, 10, false, null, "1C2420", HorizontalAlignment.CENTER, null);
            textBold = style(wb, 10, true, null, "1C2420", HorizontalAlignment.CENTER, null);
            num = style(wb, 10, false, null, "1C2420", HorizontalAlignment.CENTER, "0.00");
            numFlag = style(wb, 10, true, "9F3B2E", "FFFFFF", HorizontalAlignment.CENTER, "0.00");
            avg = style(wb, 10, true, "F2F2F2", "C00000", HorizontalAlignment.CENTER, "0.00");
            avgLabel = style(wb, 10, true, "F2F2F2", "C00000", HorizontalAlignment.CENTER, null);
            // Sample not mixed (taken from only some of the sources): amber, so it is not confused with out-of-limit red.
            numSource = style(wb, 10, true, "F6DFA4", "6B4A00", HorizontalAlignment.CENTER, "0.00");
            // "Source" row under a reading: small grey text, the sources of a not-mixed sample in amber.
            sourceLabel = style(wb, 8, false, "F7F6F1", "5F6862", HorizontalAlignment.LEFT, null);
            sourceMixed = style(wb, 8, false, "F7F6F1", "5F6862", HorizontalAlignment.CENTER, null);
            sourceNotMixed = style(wb, 8, true, "F6DFA4", "6B4A00", HorizontalAlignment.CENTER, null);
            sourceLabel.getFont().setItalic(true);
            sourceMixed.setWrapText(true);
            sourceNotMixed.setWrapText(true);
        }

        private static XSSFCellStyle style(XSSFWorkbook wb, int size, boolean bold, String fillHex, String fontHex, HorizontalAlignment align, String format) {
            XSSFFont font = wb.createFont();
            font.setFontName("Calibri");
            font.setFontHeightInPoints((short) size);
            font.setBold(bold);
            font.setColor(color(fontHex));
            XSSFCellStyle s = wb.createCellStyle();
            s.setFont(font);
            s.setAlignment(align);
            s.setVerticalAlignment(VerticalAlignment.CENTER);
            if (fillHex != null) {
                s.setFillForegroundColor(color(fillHex));
                s.setFillPattern(FillPatternType.SOLID_FOREGROUND);
            }
            s.setBorderTop(BorderStyle.THIN);
            s.setBorderBottom(BorderStyle.THIN);
            s.setBorderLeft(BorderStyle.THIN);
            s.setBorderRight(BorderStyle.THIN);
            if (format != null) s.setDataFormat(wb.createDataFormat().getFormat(format));
            return s;
        }

        private static XSSFColor color(String hex) {
            return new XSSFColor(new byte[]{(byte) Integer.parseInt(hex.substring(0, 2), 16),
                    (byte) Integer.parseInt(hex.substring(2, 4), 16), (byte) Integer.parseInt(hex.substring(4, 6), 16)}, null);
        }
    }

    // ------------------------------------------------------------------ Rice analysis

    public byte[] rice(RiceReportDto report) {
        LimitBook limits = support.limits(ReportType.RICE);
        RiceParam[] params = RiceParam.values();
        // Parameters whose sample source is shown: recorded with a source and the organization has sources for it.
        java.util.Set<RiceParam> shown = sources.findByOrgIdOrderByParameterAscSortOrderAscNameAsc(support.orgId()).stream()
                .map(s -> RiceParam.byKey(s.getParameter()).orElse(null))
                .filter(p -> p != null && p.sourced())
                .collect(java.util.stream.Collectors.toCollection(() -> java.util.EnumSet.noneOf(RiceParam.class)));
        int lastCol = params.length + 1; // time + readings + yielding
        try (XSSFWorkbook wb = new XSSFWorkbook()) {
            Styles st = new Styles(wb, "F2DCDB", "EBF1DE");
            Sheet sheet = wb.createSheet("Rice analysis");
            int r = 0;

            merged(sheet, r++, 0, lastCol, company(), st.title);
            merged(sheet, r++, 0, lastCol,
                    (report.unitName() + " " + report.shift() + " RICE ANALYSIS REPORT").toUpperCase(), st.subtitle);

            // Two header rows: stand-alone columns span both; grouped columns get the group above and the label below.
            Row h1 = sheet.createRow(r), h2 = sheet.createRow(r + 1);
            h1.setHeightInPoints(34);
            mergedCells(sheet, r, r + 1, 0, 0, "DATE: " + report.reportDate().format(DATE), st.head);
            for (int i = 0; i < params.length; i++) {
                int col = i + 1;
                RiceParam p = params[i];
                if (p.group() == null) {
                    mergedCells(sheet, r, r + 1, col, col, p.label().toUpperCase(), st.head);
                } else {
                    boolean firstOfGroup = i == 0 || !p.group().equals(params[i - 1].group());
                    if (firstOfGroup) {
                        int end = col;
                        while (end < params.length && p.group().equals(params[end].group())) end++; // params[end] is column end + 1
                        mergedCells(sheet, r, r, col, end, p.group().toUpperCase(), st.head);
                    }
                    cell(h2, col, p.label().toUpperCase(), st.head);
                }
            }
            mergedCells(sheet, r, r + 1, lastCol, lastCol, "YIELDING", st.head);
            r += 2;

            for (RiceLineDto line : report.lines()) {
                merged(sheet, r++, 0, lastCol, line.lineCode() + "  " + nvl(line.varietyLabel()), st.section);
                for (RiceReadingDto reading : line.readings()) {
                    Row row = sheet.createRow(r++);
                    cell(row, 0, time12(reading.time()), st.textBold);
                    Map<String, List<String>> chosen = reading.sources() == null ? Map.of() : reading.sources();
                    for (int i = 0; i < params.length; i++) {
                        BigDecimal v = reading.values().get(params[i].key());
                        boolean notMixed = v != null && chosen.containsKey(params[i].key());
                        number(row, i + 1, v, limits.isOut(line.lineId(), params[i].key(), v) ? st.numFlag : notMixed ? st.numSource : st.num, st.text);
                    }
                    cell(row, lastCol, "", st.text);
                    // Under it, for readings with a sample source: "Mixed" or the sources the sample came from.
                    boolean anySource = false;
                    for (RiceParam p : params) anySource |= shown.contains(p) && reading.values().get(p.key()) != null;
                    if (anySource) {
                        Row src = sheet.createRow(r++);
                        cell(src, 0, "Source", st.sourceLabel);
                        for (int i = 0; i < params.length; i++) {
                            RiceParam p = params[i];
                            if (!shown.contains(p) || reading.values().get(p.key()) == null) cell(src, i + 1, "", st.sourceMixed);
                            else if (chosen.containsKey(p.key())) cell(src, i + 1, String.join(", ", chosen.get(p.key())), st.sourceNotMixed);
                            else cell(src, i + 1, "Mixed", st.sourceMixed);
                        }
                        cell(src, lastCol, "", st.sourceMixed);
                    }
                }
                Row avg = sheet.createRow(r++);
                cell(avg, 0, "AVERAGE", st.avgLabel);
                for (int i = 0; i < params.length; i++) number(avg, i + 1, line.averages().get(params[i].key()), st.avg, st.avgLabel);
                number(avg, lastCol, line.yielding(), st.avg, st.avgLabel);
            }
            // Under the last mill: the average over every reading of every rice mill (when there is more than one).
            if (report.lines().size() > 1) {
                r++;
                Row all = sheet.createRow(r++);
                cell(all, 0, "ALL MILLS AVERAGE", st.avgLabel);
                Map<String, BigDecimal> mill = report.millAverages() == null ? Map.of() : report.millAverages();
                for (int i = 0; i < params.length; i++) number(all, i + 1, mill.get(params[i].key()), st.avg, st.avgLabel);
                number(all, lastCol, report.millYielding(), st.avg, st.avgLabel);
            }

            sheet.setColumnWidth(0, 16 * 256);
            for (int c = 1; c <= lastCol; c++) sheet.setColumnWidth(c, 11 * 256);
            sheet.createFreezePane(1, 4);
            landscape(sheet);
            return bytes(wb);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    // ------------------------------------------------------------------ Paddy dryer (paraboil)

    public byte[] dryer(DryerReportDto report) {
        LimitBook limits = support.limits(ReportType.DRYER);
        // Sheet order: S.No, Time, Variety, MC, Batch no, Dryers no, Broken, DD, Half boiled, Over boiled, Cracks,
        // Batch hours, Silo no, Operator, QC supervisor, Remarks, ADM, Shade.
        String[] heads = {"S.NO", "TIME", "VARIETY", "MC", "BATCH NO", "DRYERS NO", "BROKEN", "DD", "HALF BOILED", "OVER BOILED",
                "CRACKS", "BATCH HOURS", "SILO NO", "OPERATOR", "QC SUPERVISOR", "REMARKS", "ADM", "SHADE"};
        Map<Integer, DryerParam> numeric = Map.of(3, DryerParam.MC, 6, DryerParam.BROKEN, 7, DryerParam.DD, 8, DryerParam.HALF_BOILED,
                9, DryerParam.OVER_BOILED, 10, DryerParam.CRACKS, 11, DryerParam.BATCH_HOURS, 16, DryerParam.ADM, 17, DryerParam.SHADE);
        int lastCol = heads.length - 1;
        try (XSSFWorkbook wb = new XSSFWorkbook()) {
            Styles st = new Styles(wb, "DDEBF7", "B7DEE8");
            Sheet sheet = wb.createSheet("Paddy dryer analysis");
            int r = 0;

            merged(sheet, r++, 0, lastCol, company(), st.title);
            merged(sheet, r++, 0, lastCol, (report.unitName() + " DAY AND NIGHT PADDY DRYER ANALYSIS REPORT").toUpperCase()
                    + "     " + report.reportDate().format(DATE), st.subtitle);

            for (DryerSectionDto section : report.sections()) {
                merged(sheet, r++, 0, lastCol, section.lineCode() + " [" + nvl(section.processLabel()).toUpperCase() + "]", st.section);
                Row head = sheet.createRow(r++);
                for (int c = 0; c < heads.length; c++) {
                    cell(head, c, c == 10 ? nvl(section.defectLabel()).toUpperCase() : heads[c], st.head);
                }
                for (DryerRowDto in : section.rows()) {
                    Row row = sheet.createRow(r++);
                    String[] texts = {String.valueOf(in.serialNo()), time12(in.time()), in.variety(), null, in.batchNo(), in.dryersNo(),
                            null, null, null, null, null, null, in.siloNo(), in.operator(), in.qcSupervisor(), in.remarks(), null, null};
                    for (int c = 0; c < heads.length; c++) {
                        DryerParam p = numeric.get(c);
                        if (p == null) {
                            cell(row, c, texts[c] == null ? "-" : texts[c], st.text);
                        } else {
                            BigDecimal v = in.values().get(p.key());
                            number(row, c, v, limits.isOut(section.lineId(), p.key(), v) ? st.numFlag : st.num, st.text);
                        }
                    }
                }
                Row avg = sheet.createRow(r++);
                for (int c = 0; c < heads.length; c++) {
                    DryerParam p = numeric.get(c);
                    if (c == 0) cell(avg, c, "AVG", st.avgLabel);
                    else if (p == null || !p.averaged()) cell(avg, c, "", st.avgLabel);
                    else number(avg, c, section.averages().get(p.key()), st.avg, st.avgLabel);
                }
            }
            // Under the last line: the average over every batch of every dryer line (when there is more than one).
            if (report.sections().size() > 1) {
                r++;
                merged(sheet, r++, 0, lastCol, "ALL DRYER LINES", st.section);
                Row head = sheet.createRow(r++);
                java.util.Set<String> defects = new java.util.HashSet<>();
                for (DryerSectionDto s : report.sections()) defects.add(nvl(s.defectLabel()).toUpperCase());
                for (int c = 0; c < heads.length; c++) {
                    cell(head, c, c == 10 && defects.size() == 1 && !defects.contains("") ? defects.iterator().next() : heads[c], st.head);
                }
                Map<String, BigDecimal> all = report.lineAverages() == null ? Map.of() : report.lineAverages();
                Row avg = sheet.createRow(r++);
                for (int c = 0; c < heads.length; c++) {
                    DryerParam p = numeric.get(c);
                    if (c == 0) cell(avg, c, "AVG", st.avgLabel);
                    else if (p == null || !p.averaged()) cell(avg, c, "", st.avgLabel);
                    else number(avg, c, all.get(p.key()), st.avg, st.avgLabel);
                }
            }

            int[] widths = {6, 11, 11, 8, 10, 10, 9, 8, 12, 12, 10, 12, 9, 18, 16, 24, 8, 8};
            for (int c = 0; c < widths.length; c++) sheet.setColumnWidth(c, widths[c] * 256);
            landscape(sheet);
            return bytes(wb);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    // ------------------------------------------------------------------ helpers

    private static String nvl(String s) { return s == null ? "" : s; }

    /** "09:00" -> "09:00 AM", as the shift staff read it. */
    static String time12(String hhmm) {
        return hhmm == null ? "-" : LocalTime.parse(hhmm).format(TIME_12H);
    }

    private static void cell(Row row, int col, String value, CellStyle style) {
        Cell c = row.createCell(col);
        c.setCellValue(value);
        c.setCellStyle(style);
    }

    /** A number, or "-" (in the given text style) when the reading was left blank. */
    private static void number(Row row, int col, BigDecimal value, CellStyle numberStyle, CellStyle blankStyle) {
        Cell c = row.createCell(col);
        if (value == null) {
            c.setCellValue("-");
            c.setCellStyle(blankStyle);
        } else {
            c.setCellValue(value.doubleValue());
            c.setCellStyle(numberStyle);
        }
    }

    private static void merged(Sheet sheet, int rowIdx, int firstCol, int lastCol, String value, CellStyle style) {
        mergedCells(sheet, rowIdx, rowIdx, firstCol, lastCol, value, style);
        sheet.getRow(rowIdx).setHeightInPoints(22);
    }

    private static void mergedCells(Sheet sheet, int firstRow, int lastRow, int firstCol, int lastCol, String value, CellStyle style) {
        for (int r = firstRow; r <= lastRow; r++) {
            Row row = sheet.getRow(r) == null ? sheet.createRow(r) : sheet.getRow(r);
            for (int c = firstCol; c <= lastCol; c++) {
                Cell cell = row.getCell(c) == null ? row.createCell(c) : row.getCell(c);
                cell.setCellStyle(style);
            }
        }
        sheet.getRow(firstRow).getCell(firstCol).setCellValue(value);
        if (firstRow != lastRow || firstCol != lastCol) {
            CellRangeAddress range = new CellRangeAddress(firstRow, lastRow, firstCol, lastCol);
            sheet.addMergedRegion(range);
            RegionUtil.setBorderBottom(BorderStyle.THIN, range, sheet);
            RegionUtil.setBorderRight(BorderStyle.THIN, range, sheet);
        }
    }

    private static void landscape(Sheet sheet) {
        PrintSetup print = sheet.getPrintSetup();
        print.setLandscape(true);
        print.setPaperSize(PrintSetup.A4_PAPERSIZE);
        print.setFitWidth((short) 1);
        print.setFitHeight((short) 0);
        sheet.setFitToPage(true);
    }

    private static byte[] bytes(XSSFWorkbook wb) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        wb.write(out);
        return out.toByteArray();
    }
}
