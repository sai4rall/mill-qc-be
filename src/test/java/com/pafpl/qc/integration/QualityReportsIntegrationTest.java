package com.pafpl.qc.integration;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.MethodOrderer;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestMethodOrder;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.actuate.observability.AutoConfigureObservability;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.io.ByteArrayInputStream;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * End-to-end through the HTTP API on H2 with the real Flyway migrations. The sample day (11-11-2026) is the plant's
 * own sheets, so the averages and highlights are checked against what the paper report shows.
 */
@SpringBootTest
@AutoConfigureMockMvc
// Tests turn metrics export off by default; on here so /actuator/prometheus can be checked.
@AutoConfigureObservability
@ActiveProfiles("test")
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class QualityReportsIntegrationTest {

    private static final String SAMPLE_DAY = "2026-11-11";

    @Autowired private MockMvc mvc;
    @Autowired private ObjectMapper json;
    @Autowired private com.pafpl.qc.repository.UserSessionRepository sessionRepo;
    @Autowired private com.pafpl.qc.repository.TruckSampleRepository sampleRepo;

    @Test
    @Order(1)
    void sampleRiceReportMatchesTheSheet() throws Exception {
        String viewer = login("viewer", "TestViewer1");
        long unit = unitId(viewer);
        JsonNode report = call(get("/api/rice-reports?unitId=" + unit + "&date=" + SAMPLE_DAY + "&shift=DAY"), viewer, null, 200);

        assertThat(report.get("status").asText()).isEqualTo("SUBMITTED");
        assertThat(report.get("lines")).hasSize(4);
        JsonNode rm1 = report.get("lines").get(0), rm4 = report.get("lines").get(3);
        assertThat(rm1.get("lineCode").asText()).isEqualTo("RM-1");
        assertThat(rm1.get("varietyLabel").asText()).isEqualTo("B/1010");
        assertThat(rm1.get("readings")).hasSize(4);
        // The average row of the sheet for RM-1.
        Map<String, String> expected = Map.of("brownRiceBroken", "5.00", "vta1Broken", "5.75", "silky1Broken", "9.23", "silky2Dd", "6.10",
                "finalBroken", "5.08", "finalDd", "2.35", "rejectionWhite", "17.50", "rejectionPaddy", "0.00", "mc", "13.98", "kett", "30.75");
        expected.forEach((key, value) -> assertThat(rm1.get("averages").get(key).decimalValue()).as(key).isEqualByComparingTo(value));
        assertThat(rm1.get("yielding").decimalValue()).isEqualByComparingTo("59.97");
        // RM-4 has blanks in the first three rows: the average is over the one value entered.
        assertThat(rm4.get("readings").get(0).get("values").get("brownRiceBroken").isNull()).isTrue();
        assertThat(rm4.get("averages").get("brownRiceBroken").decimalValue()).isEqualByComparingTo("7.30");
        assertThat(rm4.get("averages").get("silky1Broken").decimalValue()).isEqualByComparingTo("13.00");
        // One reading is over the starter limits: RM-3 final broken 8.10 (limit 8).
        assertThat(report.get("outOfLimitCount").asInt()).isEqualTo(1);
        // Under the last mill: each column averaged over every reading of every mill (blanks ignored), and the yieldings.
        for (String key : List.of("brownRiceBroken", "finalBroken", "mc")) {
            BigDecimal sum = BigDecimal.ZERO; int n = 0;
            for (JsonNode line : report.get("lines")) for (JsonNode x : line.get("readings")) {
                JsonNode v = x.get("values").get(key);
                if (v != null && !v.isNull()) { sum = sum.add(v.decimalValue()); n++; }
            }
            assertThat(report.get("millAverages").get(key).decimalValue()).as(key)
                    .isEqualByComparingTo(sum.divide(BigDecimal.valueOf(n), 2, java.math.RoundingMode.HALF_UP));
        }
        BigDecimal yields = BigDecimal.ZERO; int withYield = 0;
        for (JsonNode line : report.get("lines")) if (!line.get("yielding").isNull()) { yields = yields.add(line.get("yielding").decimalValue()); withYield++; }
        assertThat(report.get("millYielding").decimalValue()).isEqualByComparingTo(yields.divide(BigDecimal.valueOf(withYield), 2, java.math.RoundingMode.HALF_UP));
    }

    @Test
    @Order(2)
    void sampleDryerReportMatchesTheSheet() throws Exception {
        String viewer = login("viewer", "TestViewer1");
        JsonNode report = call(get("/api/dryer-reports?unitId=" + unitId(viewer) + "&date=" + SAMPLE_DAY), viewer, null, 200);

        assertThat(report.get("sections")).hasSize(5);
        JsonNode pb1 = report.get("sections").get(0), ip4 = report.get("sections").get(2);
        assertThat(pb1.get("lineCode").asText()).isEqualTo("PB-1");
        assertThat(pb1.get("rows")).hasSize(13);
        assertThat(pb1.get("rows").get(0).get("operator").asText()).isEqualTo("ABHISHEK");
        assertThat(pb1.get("averages").get("mc").decimalValue()).isEqualByComparingTo("12.42");     // sheet: 12.4
        assertThat(pb1.get("averages").get("broken").decimalValue()).isEqualByComparingTo("5.85");  // sheet: 5.8
        assertThat(pb1.get("averages").get("halfBoiled").decimalValue()).isEqualByComparingTo("2.25"); // two values entered
        assertThat(pb1.get("averages").has("batchHours")).isFalse();                                // not averaged on the sheet
        assertThat(ip4.get("defectLabel").asText()).isEqualTo("Chakey");
        assertThat(ip4.get("averages").get("cracks").decimalValue()).isEqualByComparingTo("7.50");
        assertThat(ip4.get("averages").has("overBoiled")).isFalse();                                // column left blank
        // Highlighted like the sheet: PB-1 broken 9.0, 10.5, 8.0, 9.5 and ADM 8.5, 7.5; PB-2 broken 7.0 and DD 10.5.
        assertThat(report.get("outOfLimitCount").asInt()).isEqualTo(8);

        // Under the last line: every batch of every dryer line, each counting once.
        for (String key : new String[]{"mc", "broken", "dd", "cracks"}) {
            BigDecimal sum = BigDecimal.ZERO; int n = 0;
            for (JsonNode s : report.get("sections")) for (JsonNode row : s.get("rows")) {
                JsonNode v = row.get("values").get(key);
                if (v != null && !v.isNull()) { sum = sum.add(v.decimalValue()); n++; }
            }
            assertThat(report.get("lineAverages").get(key).decimalValue()).as(key)
                    .isEqualByComparingTo(sum.divide(BigDecimal.valueOf(n), 2, java.math.RoundingMode.HALF_UP));
        }
        assertThat(report.get("lineAverages").has("batchHours")).isFalse();
    }

    @Test
    @Order(3)
    void recordsSubmitsLocksAndReopensARiceReport() throws Exception {
        String qc = login("qc", "TestQuality1"), admin = login("admin", "TestAdmin1"), viewer = login("viewer", "TestViewer1");
        long unit = unitId(qc);
        long rm1 = lineId(qc, "RM-1"), pb1 = lineId(qc, "PB-1");
        String day = LocalDate.now().minusDays(1).toString();

        // Nothing yet for that day.
        call(get("/api/rice-reports?unitId=" + unit + "&date=" + day + "&shift=DAY"), qc, null, 204);

        // A viewer cannot record; validation rejects bad input.
        call(put("/api/rice-reports"), viewer, riceBody(unit, day, rm1, "09:00", Map.of("finalBroken", 5.2)), 403);
        call(put("/api/rice-reports"), qc, riceBody(unit, LocalDate.now().plusDays(3).toString(), rm1, "09:00", Map.of("mc", 13)), 400);
        call(put("/api/rice-reports"), qc, riceBody(unit, day, rm1, "9am", Map.of("mc", 13)), 400);
        call(put("/api/rice-reports"), qc, riceBody(unit, day, rm1, "09:00", Map.of("mc", 1000)), 400);
        call(put("/api/rice-reports"), qc, riceBody(unit, day, rm1, "09:00", Map.of("moisture", 13)), 400);   // unknown reading
        call(put("/api/rice-reports"), qc, riceBody(unit, day, pb1, "09:00", Map.of("mc", 13)), 404);         // a dryer line

        // Save a draft: MC 15.2 is over the limit (12 to 14.5); the empty 12:00 row is not stored.
        Map<String, Object> body = riceBody(unit, day, rm1, "09:00", Map.of("finalBroken", 5.2, "mc", 15.2));
        ((List<Object>) ((Map<String, Object>) ((List<Object>) body.get("lines")).get(0)).get("readings")).add(Map.of("time", "12:00", "values", Map.of()));
        JsonNode saved = call(put("/api/rice-reports"), qc, body, 200);
        long id = saved.get("id").asLong();
        assertThat(saved.get("status").asText()).isEqualTo("DRAFT");
        assertThat(saved.get("lines").get(0).get("readings")).hasSize(1);
        assertThat(saved.get("outOfLimitCount").asInt()).isEqualTo(1);
        assertThat(saved.get("audit").get("createdBy").asText()).isEqualTo("qc");

        // Saving a rice mill again needs that line's version as the screen loaded it: without it, or with an old one, it
        // is refused (someone else's work would be overwritten); with it, the line's contents are replaced.
        long lineVersion = saved.get("lines").get(0).get("version").asLong();
        assertThat(saved.get("lines").get(0).get("state").get("status").asText()).isEqualTo("DRAFT");
        Map<String, Object> next = riceBody(unit, day, rm1, "09:00", Map.of("finalBroken", 5.4, "mc", 13.9));
        next.put("version", saved.get("version").asLong());
        call(put("/api/rice-reports"), qc, next, 409);
        firstLine(next).put("version", lineVersion - 1);
        call(put("/api/rice-reports"), qc, next, 409);
        firstLine(next).put("version", lineVersion);
        JsonNode again = call(put("/api/rice-reports"), qc, next, 200);
        assertThat(again.get("lines").get(0).get("version").asLong()).isGreaterThan(lineVersion);
        call(put("/api/rice-reports"), admin, next, 409); // the same screen saved again after qc's save: out of date

        // Another rice mill of the same report is saved without touching RM-1, even from a screen that loaded the report earlier.
        long rm2 = lineId(qc, "RM-2");
        Map<String, Object> other = riceBody(unit, day, rm2, "09:00", Map.of("finalBroken", 4.0));
        other.put("version", saved.get("version").asLong());
        JsonNode both = call(put("/api/rice-reports"), admin, other, 200);
        assertThat(both.get("lines")).hasSize(2);
        assertThat(both.get("lines").get(0).get("averages").get("finalBroken").decimalValue()).isEqualByComparingTo("5.40");
        // Clearing RM-2 again (a line sent with nothing in it).
        Map<String, Object> clear = new HashMap<>(Map.of("unitId", unit, "reportDate", day, "shift", "DAY", "version", both.get("version").asLong(),
                "lines", List.of(Map.of("lineId", rm2, "readings", List.of(), "version", both.get("lines").get(1).get("version").asLong()))));
        again = call(put("/api/rice-reports"), admin, clear, 200);
        assertThat(again.get("lines")).hasSize(1);
        assertThat(again.get("id").asLong()).isEqualTo(id);
        assertThat(again.get("outOfLimitCount").asInt()).isZero();
        assertThat(again.get("lines").get(0).get("averages").get("finalBroken").decimalValue()).isEqualByComparingTo("5.40");

        // Submit locks it; only an admin can reopen.
        JsonNode submitted = call(post("/api/rice-reports/" + id + "/submit"), qc, null, 200);
        assertThat(submitted.get("audit").get("submittedBy").asText()).isEqualTo("qc");
        assertThat(submitted.get("status").asText()).isEqualTo("SUBMITTED");
        assertThat(submitted.get("lines").get(0).get("state").get("status").asText()).isEqualTo("SUBMITTED");
        Map<String, Object> locked = riceBody(unit, day, rm1, "09:00", Map.of("mc", 13));
        firstLine(locked).put("version", submitted.get("lines").get(0).get("version").asLong());
        call(put("/api/rice-reports"), qc, locked, 409);
        call(post("/api/rice-reports/" + id + "/reopen"), qc, null, 403);
        call(delete("/api/rice-reports/" + id), qc, null, 403);
        assertThat(call(post("/api/rice-reports/" + id + "/reopen"), admin, null, 200).get("status").asText()).isEqualTo("DRAFT");
        call(delete("/api/rice-reports/" + id), qc, null, 204);
        call(get("/api/rice-reports/" + id), qc, null, 404);
    }

    @Test
    @Order(4)
    void recordsADryerReportAndNumbersTheRows() throws Exception {
        String qc = login("qc", "TestQuality1");
        long unit = unitId(qc);
        long pb1 = lineId(qc, "PB-1");
        String day = LocalDate.now().minusDays(1).toString();

        List<Object> rows = new ArrayList<>();
        rows.add(row("09:50", "140", Map.of("mc", 12.2, "broken", 9.0, "dd", 4.0, "adm", 8.5)));
        rows.add(Map.of("values", Map.of()));                                             // an untouched grid row
        rows.add(row("10:00", "141", Map.of("mc", 12.4, "broken", 5.0, "dd", 5.0)));
        Map<String, Object> body = Map.of("unitId", unit, "reportDate", day, "sections", List.of(Map.of("lineId", pb1, "rows", rows)));

        // Operators and QC supervisors are the unit's operator (QC) and supervisor (viewer) accounts, not typed names.
        JsonNode people = call(get("/api/masters/people?unitId=" + unit), qc, null, 200);
        assertThat(people.get("operators").toString()).contains("QC Supervisor").doesNotContain("Management");
        assertThat(people.get("supervisors").toString()).contains("Management (view only)").doesNotContain("QC Supervisor");
        Map<String, Object> stranger = new HashMap<>(row("09:50", "140", Map.of("mc", 12.2)));
        stranger.put("operator", "LAL BABU");
        call(put("/api/dryer-reports"), qc, Map.of("unitId", unit, "reportDate", day, "sections", List.of(Map.of("lineId", pb1, "rows", List.of(stranger)))), 400);
        stranger.put("operator", "QC Supervisor");
        stranger.put("qcSupervisor", "QC Supervisor"); // an operator is not a supervisor
        call(put("/api/dryer-reports"), qc, Map.of("unitId", unit, "reportDate", day, "sections", List.of(Map.of("lineId", pb1, "rows", List.of(stranger)))), 400);

        JsonNode saved = call(put("/api/dryer-reports"), qc, body, 200);
        JsonNode section = saved.get("sections").get(0);
        assertThat(section.get("rows")).hasSize(2);
        assertThat(section.get("rows").get(1).get("serialNo").asInt()).isEqualTo(2);
        assertThat(section.get("rows").get(0).get("variety").asText()).isEqualTo("1010");   // the line's default variety
        assertThat(section.get("rows").get(0).get("operator").asText()).isEqualTo("QC Supervisor"); // spelled as the account has it
        assertThat(section.get("averages").get("broken").decimalValue()).isEqualByComparingTo("7.00");
        assertThat(saved.get("outOfLimitCount").asInt()).isEqualTo(2);                       // broken 9.0 and ADM 8.5

        long id = saved.get("id").asLong();
        call(post("/api/dryer-reports/" + id + "/submit"), qc, null, 200);
        call(put("/api/dryer-reports"), qc, body, 409);
        call(post("/api/dryer-reports/" + id + "/reopen"), login("admin", "TestAdmin1"), null, 200);
        call(delete("/api/dryer-reports/" + id), qc, null, 204);
    }

    @Test
    @Order(5)
    void listsReportsAndBuildsTheDashboard() throws Exception {
        String viewer = login("viewer", "TestViewer1");
        JsonNode all = call(get("/api/reports?from=2026-11-01&to=2026-11-11"), viewer, null, 200);
        assertThat(all).hasSize(2);
        assertThat(call(get("/api/reports?from=2026-11-01&to=2026-11-11&type=DRYER"), viewer, null, 200)).hasSize(1);
        assertThat(call(get("/api/reports?from=2026-11-01&to=2026-11-11&status=DRAFT"), viewer, null, 200)).isEmpty();
        assertThat(call(get("/api/reports?from=2026-11-01&to=2026-11-11&flagged=true"), viewer, null, 200)).hasSize(2);
        call(get("/api/reports?from=2026-11-11&to=2026-11-01"), viewer, null, 400);
        call(get("/api/reports?from=2020-01-01&to=2026-11-11"), viewer, null, 400);

        JsonNode dash = call(get("/api/dashboard?from=2026-11-05&to=2026-11-11"), viewer, null, 200);
        JsonNode kpis = dash.get("kpis");
        assertThat(kpis.get("reports").asInt()).isEqualTo(2);
        assertThat(kpis.get("outOfLimit").asInt()).isEqualTo(9);
        assertThat(kpis.get("dryerBatches").asInt()).isEqualTo(33);
        assertThat(kpis.get("riceYield").decimalValue()).isEqualByComparingTo("56.87"); // (59.97 + 55.58 + 55.14 + 56.77) / 4
        assertThat(dash.get("previous").get("reports").asInt()).isZero();
        assertThat(dash.get("riceTrend")).hasSize(4);
        assertThat(dash.get("dryerTrend")).hasSize(5);
        assertThat(dash.get("lines")).hasSize(9);
        assertThat(dash.get("flags").get(0).get("parameter").asText()).isEqualTo("broken"); // most frequent
        assertThat(dash.get("flags").get(0).get("count").asInt()).isEqualTo(5);
    }

    @Test
    @Order(6)
    void exportsExcelLaidOutLikeTheSheets() throws Exception {
        String viewer = login("viewer", "TestViewer1");
        long unit = unitId(viewer);
        long riceId = call(get("/api/rice-reports?unitId=" + unit + "&date=" + SAMPLE_DAY + "&shift=DAY"), viewer, null, 200).get("id").asLong();
        long dryerId = call(get("/api/dryer-reports?unitId=" + unit + "&date=" + SAMPLE_DAY), viewer, null, 200).get("id").asLong();

        MvcResult rice = mvc.perform(get("/api/rice-reports/" + riceId + "/export.xlsx").header("Authorization", "Bearer " + viewer))
                .andExpect(status().isOk()).andReturn();
        assertThat(rice.getResponse().getHeader("Content-Disposition")).contains("Rice_Analysis_Unit_1_2026-11-11_DAY.xlsx");
        try (Workbook wb = new XSSFWorkbook(new ByteArrayInputStream(rice.getResponse().getContentAsByteArray()))) {
            Sheet sheet = wb.getSheetAt(0);
            assertThat(sheet.getRow(1).getCell(0).getStringCellValue()).isEqualTo("UNIT 1 DAY RICE ANALYSIS REPORT");
            assertThat(sheet.getRow(2).getCell(0).getStringCellValue()).isEqualTo("DATE: 11-11-2026");
            assertThat(sheet.getRow(4).getCell(0).getStringCellValue()).startsWith("RM-1");
            assertThat(sheet.getRow(5).getCell(0).getStringCellValue()).isEqualTo("09:00 AM");
            assertThat(sheet.getRow(5).getCell(1).getNumericCellValue()).isEqualTo(5.5);
            assertThat(sheet.getRow(9).getCell(0).getStringCellValue()).isEqualTo("AVERAGE");
            assertThat(sheet.getRow(9).getCell(15).getNumericCellValue()).isEqualTo(59.97); // yielding
        }

        MvcResult dryer = mvc.perform(get("/api/dryer-reports/" + dryerId + "/export.xlsx").header("Authorization", "Bearer " + viewer))
                .andExpect(status().isOk()).andReturn();
        try (Workbook wb = new XSSFWorkbook(new ByteArrayInputStream(dryer.getResponse().getContentAsByteArray()))) {
            Sheet sheet = wb.getSheetAt(0);
            assertThat(sheet.getRow(2).getCell(0).getStringCellValue()).isEqualTo("PB-1 [PARABOILING PROCESS]");
            assertThat(sheet.getRow(4).getCell(13).getStringCellValue()).isEqualTo("ABHISHEK");
            // Broken 9.0 on the first row is out of limit: filled dark red, as in the approved design.
            assertThat(((org.apache.poi.xssf.usermodel.XSSFCellStyle) sheet.getRow(4).getCell(6).getCellStyle()).getFillForegroundColorColor().getARGBHex())
                    .endsWith("9F3B2E");
        }
    }

    @Test
    @Order(7)
    void adminManagesLimitsUsersAndMasters() throws Exception {
        String admin = login("admin", "TestAdmin1"), qc = login("qc", "TestQuality1");
        long unit = unitId(admin);

        // Settings are admin-only.
        call(put("/api/admin/limits"), qc, Map.of("reportType", "RICE", "parameter", "finalBroken", "maxValue", 7), 403);
        call(get("/api/admin/users"), qc, null, 403);

        // Tightening a limit recounts existing reports: RM-3 has final broken 8.10, 7.60, 7.80, 8.00 -> all four now out.
        call(put("/api/admin/limits"), admin, Map.of("reportType", "RICE", "parameter", "finalBroken", "maxValue", 7), 200);
        JsonNode rice = call(get("/api/rice-reports?unitId=" + unit + "&date=" + SAMPLE_DAY + "&shift=DAY"), admin, null, 200);
        assertThat(rice.get("outOfLimitCount").asInt()).isEqualTo(4);
        call(put("/api/admin/limits"), admin, Map.of("reportType", "RICE", "parameter", "finalBroken", "minValue", 9, "maxValue", 7), 400);
        call(put("/api/admin/limits"), admin, Map.of("reportType", "RICE", "parameter", "cracks", "maxValue", 7), 400); // not a rice reading
        call(put("/api/admin/limits"), admin, Map.of("reportType", "RICE", "parameter", "finalBroken", "maxValue", 8), 200);

        // A new account gets a generated password that works once handed over.
        JsonNode created = call(post("/api/admin/users"), admin, Map.of("username", "lab.ravi", "fullName", "Ravi", "role", "QC_SUPERVISOR", "unitId", unit), 201);
        String password = created.get("generatedPassword").asText();
        assertThat(password).hasSize(12);
        String ravi = login("lab.ravi", password);
        call(post("/api/admin/users"), admin, Map.of("username", "lab.ravi", "fullName", "Ravi", "role", "VIEWER"), 409);
        call(post("/api/admin/users"), admin, Map.of("username", "Bad Name", "fullName", "x", "role", "VIEWER"), 400);

        // The user picks a look and language, and changes the password; the old token stops working.
        assertThat(call(put("/api/auth/preferences"), ravi, Map.of("theme", "control-room", "language", "te"), 200).get("theme").asText()).isEqualTo("control-room");
        call(put("/api/auth/preferences"), ravi, Map.of("theme", "neon"), 400);
        call(post("/api/auth/change-password"), ravi, Map.of("currentPassword", "wrong", "newPassword", "Newpass123"), 400);
        call(post("/api/auth/change-password"), ravi, Map.of("currentPassword", password, "newPassword", "short1"), 400);
        String fresh = call(post("/api/auth/change-password"), ravi, Map.of("currentPassword", password, "newPassword", "Newpass123"), 200).get("token").asText();
        assertThat(call(get("/api/auth/me"), fresh, null, 200).get("language").asText()).isEqualTo("te");

        // Deactivated users are signed out; the last admin cannot be removed.
        long raviId = created.get("user").get("id").asLong();
        call(put("/api/admin/users/" + raviId), admin, Map.of("fullName", "Ravi", "role", "QC_SUPERVISOR", "active", false, "unitId", unit), 200);
        call(get("/api/auth/me"), fresh, null, 401);
        long adminId = call(get("/api/auth/me"), admin, null, 200).get("id").asLong();
        call(put("/api/admin/users/" + adminId), admin, Map.of("fullName", "Administrator", "role", "VIEWER", "active", true), 409);

        // Masters: units and lines are kept by the organization's admin, support and the dev admin; varieties and sample
        // sources only by support / the dev admin; QC people none of them. A new line appears in the bootstrap; duplicates are refused.
        String dev = login("devadmin", "TestDevAdmin1");
        call(post("/api/catalog/units"), qc, Map.of("name", "Zeta Unit"), 403);
        JsonNode zeta = call(post("/api/catalog/units"), admin, Map.of("name", "Zeta Unit"), 201);
        call(post("/api/catalog/units"), admin, Map.of("name", "zeta unit"), 409);
        JsonNode zetaLine = call(post("/api/catalog/lines"), admin, Map.of("unitId", zeta.get("id").asLong(), "code", "RM-Z", "lineType", "RICE"), 201);
        call(put("/api/catalog/lines/" + zetaLine.get("id").asLong()), admin, Map.of("unitId", zeta.get("id").asLong(), "code", "RM-Z", "lineType", "RICE", "active", false), 200);
        call(put("/api/catalog/units/" + zeta.get("id").asLong()), admin, Map.of("name", "Zeta Unit", "active", false), 200);
        call(post("/api/catalog/varieties"), qc, Map.of("name", "ZETA VARIETY"), 403);
        call(post("/api/catalog/varieties"), admin, Map.of("name", "SWARNA 2 GRADE " + "12".repeat(8)), 400); // 31 characters
        JsonNode variety = call(post("/api/catalog/varieties"), admin, Map.of("name", "zeta variety"), 201);
        assertThat(variety.get("name").asText()).isEqualTo("ZETA VARIETY");
        call(put("/api/catalog/varieties/" + variety.get("id").asLong()), admin, Map.of("name", "ZETA VARIETY", "active", false), 200);
        call(post("/api/catalog/sources"), qc, Map.of("parameter", "brownRiceBroken", "name", "Zeta"), 403);
        // The org admin keeps sample sources too (Settings → Sample sources).
        JsonNode zetaSource = call(post("/api/catalog/sources"), admin, Map.of("parameter", "brownRiceBroken", "name", "Zeta", "sortOrder", 9), 201);
        call(put("/api/catalog/sources/" + zetaSource.get("id").asLong()), admin, Map.of("parameter", "brownRiceBroken", "name", "ZETA", "active", false), 200);
        // A line's process and default variety come from the lists: typed values are refused. Processes: support / dev admin only.
        callOrg(post("/api/catalog/lines"), dev, 1, Map.of("unitId", unit, "code", "rm-5", "lineType", "RICE", "defaultVariety", "6", "sortOrder", 5), 400);
        callOrg(post("/api/catalog/lines"), dev, 1, Map.of("unitId", unit, "code", "rm-5", "lineType", "RICE", "processLabel", "3", "sortOrder", 5), 400);
        callOrg(post("/api/catalog/lines"), dev, 1, Map.of("unitId", unit, "code", "rm-5", "lineType", "RICE", "processLabel", "Paraboiling process", "sortOrder", 5), 400); // a dryer process
        call(post("/api/catalog/processes"), admin, Map.of("lineType", "RICE", "name", "Double boiled"), 403);
        call(post("/api/admin/lookups"), admin, Map.of("kind", "RICE_PROCESS", "name", "Double boiled"), 400);
        JsonNode process = callOrg(post("/api/catalog/processes"), dev, 1, Map.of("lineType", "RICE", "name", "Double  boiled"), 201);
        assertThat(process.get("name").asText()).isEqualTo("Double boiled"); // processes keep their spelling
        assertThat(process.get("kind").asText()).isEqualTo("RICE_PROCESS");
        callOrg(post("/api/catalog/processes"), dev, 1, Map.of("lineType", "RICE", "name", "double boiled"), 409);
        JsonNode rm5 = callOrg(post("/api/catalog/lines"), dev, 1, Map.of("unitId", unit, "code", "rm-5", "lineType", "RICE", "processLabel", "double boiled", "defaultVariety", "swarna", "sortOrder", 5), 201);
        assertThat(rm5.get("processLabel").asText()).isEqualTo("Double boiled");
        assertThat(rm5.get("defaultVariety").asText()).isEqualTo("SWARNA");
        // Switching a process off keeps it on the lines that have it, and they still save; new lines cannot pick it.
        callOrg(put("/api/catalog/processes/" + process.get("id").asLong()), dev, 1, Map.of("lineType", "RICE", "name", "Double boiled", "active", false), 200);
        callOrg(put("/api/catalog/lines/" + rm5.get("id").asLong()), dev, 1, Map.of("unitId", unit, "code", "RM-5", "lineType", "RICE", "processLabel", "Double boiled", "defaultVariety", "SWARNA", "sortOrder", 6), 200);
        callOrg(post("/api/catalog/lines"), dev, 1, Map.of("unitId", unit, "code", "RM-6", "lineType", "RICE", "processLabel", "Double boiled"), 400);
        callOrg(post("/api/catalog/lines"), dev, 1, Map.of("unitId", unit, "code", "RM-5", "lineType", "RICE"), 409);
        assertThat(lineId(admin, "RM-5")).isPositive();
        call(post("/api/admin/lookups"), admin, Map.of("kind", "OPERATOR", "name", "  new   operator "), 201);
        assertThat(call(get("/api/masters"), qc, null, 200).get("lookups").toString()).contains("NEW OPERATOR");
    }

    @Test
    @Order(8)
    void signInIsRequiredAndWrongPasswordsAreRefused() throws Exception {
        call(get("/api/reports"), null, null, 401);
        call(post("/api/auth/login"), null, Map.of("username", "admin", "password", "nope"), 401);
        call(post("/api/auth/login"), null, Map.of("username", "", "password", ""), 400);
        mvc.perform(get("/api/reports").header("Authorization", "Bearer not-a-token")).andExpect(status().isUnauthorized());
    }


    @Test
    @Order(9)
    void organizationsKeepTheirDataApartAndTheDevAdminManagesThem() throws Exception {
        String dev = login("devadmin", "TestDevAdmin1"), admin = login("admin", "TestAdmin1");

        // A dev admin belongs to no organization: it must choose one for ordinary screens.
        call(get("/api/masters"), dev, null, 400);
        call(get("/api/dev/orgs"), admin, null, 403);

        // A new organization comes with its first unit and its first admin.
        JsonNode created = call(post("/api/dev/orgs"), dev, Map.of("name", "Green Valley Mills", "adminUsername", "gv.admin", "adminFullName", "GV Admin"), 201);
        long gvOrg = created.get("org").get("id").asLong();
        assertThat(created.get("org").get("admins").asInt()).isEqualTo(1);
        call(post("/api/dev/orgs"), dev, Map.of("name", "green valley mills", "adminUsername", "gv.other", "adminFullName", "Xavier"), 409);
        String gv = firstLogin("gv.admin", created.get("admin").get("generatedPassword").asText());

        // It sees only its own units, lines, reports and users.
        JsonNode masters = call(get("/api/masters"), gv, null, 200);
        assertThat(masters.get("units")).hasSize(1);
        assertThat(masters.get("lines")).isEmpty();
        assertThat(call(get("/api/reports?from=2026-11-01&to=" + SAMPLE_DAY), gv, null, 200)).isEmpty();
        long pafplReport = call(get("/api/reports?from=2026-11-01&to=" + SAMPLE_DAY), admin, null, 200).get(0).get("id").asLong();
        call(get("/api/rice-reports/" + pafplReport), gv, null, 404);
        call(get("/api/dryer-reports/" + pafplReport), gv, null, 404);
        long pafplUnit = unitId(admin);
        call(get("/api/rice-reports?unitId=" + pafplUnit + "&date=" + SAMPLE_DAY + "&shift=DAY"), gv, null, 404);
        JsonNode gvUsers = call(get("/api/admin/users"), gv, null, 200);
        assertThat(gvUsers).hasSize(1);
        long gvAdminId = gvUsers.get(0).get("id").asLong();

        // Admins add, delete and reset users of their own organization only.
        call(delete("/api/admin/users/" + gvAdminId), gv, null, 409); // not yourself
        long gvUnit = masters.get("units").get(0).get("id").asLong();
        call(post("/api/admin/users"), gv, Map.of("username", "gv.clerk", "fullName", "Clerk", "role", "VIEWER", "unitId", pafplUnit), 404); // another organization's unit
        JsonNode clerk = call(post("/api/admin/users"), gv, Map.of("username", "gv.clerk", "fullName", "Clerk", "role", "VIEWER", "unitId", gvUnit), 201);
        long clerkId = clerk.get("user").get("id").asLong();
        call(delete("/api/admin/users/" + clerkId), admin, null, 404);      // another organization's user
        call(post("/api/admin/users/" + clerkId + "/reset-password"), admin, null, 404);
        call(post("/api/admin/users/" + clerkId + "/reset-password"), gv, null, 200);
        call(delete("/api/admin/users/" + clerkId), gv, null, 204);
        call(post("/api/auth/login"), null, Map.of("username", "gv.clerk", "password", clerk.get("generatedPassword").asText()), 401);
        call(post("/api/admin/users"), gv, Map.of("username", "gv.dev", "fullName", "x", "role", "DEV_ADMIN"), 400);

        // The dev admin works inside an organization by naming it: adds a second admin, then removes the first.
        JsonNode second = callOrg(post("/api/admin/users"), dev, gvOrg, Map.of("username", "gv.second", "fullName", "Second", "role", "ADMIN"), 201);
        assertThat(callOrg(get("/api/admin/users"), dev, gvOrg, null, 200)).hasSize(2);
        callOrg(post("/api/admin/users/" + gvAdminId + "/reset-password"), dev, gvOrg, null, 200);
        callOrg(delete("/api/admin/users/" + gvAdminId), dev, gvOrg, null, 204);
        long secondId = second.get("user").get("id").asLong();
        callOrg(delete("/api/admin/users/" + secondId), dev, gvOrg, null, 409); // the last admin stays
        callOrg(get("/api/admin/users"), dev, 999_999, null, 404);

        // Switching an organization off stops its users signing in.
        String secondToken = login("gv.second", second.get("generatedPassword").asText());
        call(put("/api/dev/orgs/" + gvOrg), dev, Map.of("name", "Green Valley Mills", "active", false), 200);
        call(get("/api/auth/me"), secondToken, null, 401);
        call(post("/api/auth/login"), null, Map.of("username", "gv.second", "password", second.get("generatedPassword").asText()), 403); // "account inactive"
        assertThat(call(get("/api/auth/me"), dev, null, 200).get("role").asText()).isEqualTo("DEV_ADMIN");
    }


    @Test
    @Order(10)
    void supportUsersAreLoggedAndTheDevAdminCanRollAnythingBack() throws Exception {
        String dev = login("devadmin", "TestDevAdmin1");

        // The dev admin adds a support user; support works in an organization it names, with limited rights.
        JsonNode created = call(post("/api/dev/staff"), dev, Map.of("username", "help.desk", "fullName", "Help Desk", "role", "SUPPORT"), 201);
        String support = firstLogin("help.desk", created.get("generatedPassword").asText());
        call(get("/api/dev/orgs"), support, null, 200);
        call(get("/api/dev/users"), support, null, 403);
        call(get("/api/dev/activity"), support, null, 403);
        long org = 1;
        callOrg(put("/api/admin/limits"), support, org, Map.of("reportType", "RICE", "parameter", "finalBroken", "maxValue", 7), 403);
        callOrg(post("/api/admin/users"), support, org, Map.of("username", "x.y", "fullName", "Xy", "role", "VIEWER"), 400); // needs a unit
        callOrg(post("/api/admin/users"), support, org, Map.of("username", "x.y", "fullName", "Xy", "role", "SUPPORT"), 400);

        // Support resets a password and records a report (two autosaves).
        long qcId = -1;
        for (JsonNode u : callOrg(get("/api/admin/users"), support, org, null, 200)) if (u.get("username").asText().equals("qc")) qcId = u.get("id").asLong();
        callOrg(post("/api/admin/users/" + qcId + "/reset-password"), support, org, null, 200);
        call(post("/api/auth/login"), null, Map.of("username", "qc", "password", "TestQuality1"), 401);
        long unit = callOrg(get("/api/masters"), support, org, null, 200).get("units").get(0).get("id").asLong();
        long rm1 = -1;
        for (JsonNode l : callOrg(get("/api/masters"), support, org, null, 200).get("lines")) if (l.get("code").asText().equals("RM-1")) rm1 = l.get("id").asLong();
        String day = "2026-11-05";
        JsonNode first = callOrg(put("/api/rice-reports"), support, org, riceBody(unit, day, rm1, "09:00", Map.of("mc", 13.1)), 200);
        Map<String, Object> second = riceBody(unit, day, rm1, "09:00", Map.of("mc", 13.2));
        second.put("version", first.get("version").asLong());
        firstLine(second).put("version", first.get("lines").get(0).get("version").asLong());
        callOrg(put("/api/rice-reports"), support, org, second, 200);

        // The dev admin sees all of it: the sign-in, the first password change, the reset, and one merged save.
        JsonNode log = call(get("/api/dev/activity?actor=help.desk&from=2020-01-01"), dev, null, 200);
        List<String> actions = new ArrayList<>();
        log.forEach(e -> actions.add(e.get("action").asText()));
        assertThat(actions).containsExactly("SAVE", "RESET_PASSWORD", "CHANGE_PASSWORD", "LOGIN");
        JsonNode save = log.get(0), reset = log.get(1), signIn = log.get(3);
        assertThat(signIn.get("canRollBack").asBoolean()).isFalse();
        JsonNode detail = call(get("/api/dev/activity/" + reset.get("id").asLong()), dev, null, 200);
        assertThat(detail.get("before").get("password").asText()).isEqualTo("(old password)"); // hashes never leave the server
        assertThat(detail.get("after").get("password").asText()).isEqualTo("(new password)");

        // Rolling back the save removes the report support created; rolling back the reset restores the old password.
        call(post("/api/dev/activity/" + save.get("id").asLong() + "/rollback"), dev, null, 200);
        assertThat(callOrg(get("/api/reports?from=" + day + "&to=" + day + "&type=RICE"), dev, org, null, 200)).isEmpty();
        call(post("/api/dev/activity/" + save.get("id").asLong() + "/rollback"), dev, null, 409); // already rolled back
        call(post("/api/dev/activity/" + reset.get("id").asLong() + "/rollback"), dev, null, 200);
        login("qc", "TestQuality1");
        call(post("/api/dev/activity/" + signIn.get("id").asLong() + "/rollback"), dev, null, 409);

        // The dev admin can switch anyone off; an older change cannot be rolled back over a newer one.
        long viewerId = -1;
        for (JsonNode u : call(get("/api/dev/users"), dev, null, 200)) if (u.get("username").asText().equals("viewer")) viewerId = u.get("id").asLong();
        call(put("/api/dev/users/" + viewerId + "/active"), dev, Map.of("active", false), 200);
        call(post("/api/auth/login"), null, Map.of("username", "viewer", "password", "TestViewer1"), 403);
        call(put("/api/dev/users/" + viewerId + "/active"), dev, Map.of("active", true), 200);
        call(put("/api/dev/users/" + viewerId + "/active"), dev, Map.of("active", false), 200);
        JsonNode changes = call(get("/api/dev/activity?targetType=USER&action=UPDATE&from=2020-01-01"), dev, null, 200);
        long newest = changes.get(0).get("id").asLong(), older = changes.get(1).get("id").asLong();
        assertThat(changes.get(1).get("canRollBack").asBoolean()).isFalse();
        call(post("/api/dev/activity/" + older + "/rollback"), dev, null, 409);
        call(post("/api/dev/activity/" + newest + "/rollback"), dev, null, 200);
        login("viewer", "TestViewer1");
        assertThat(call(get("/api/dev/activity?action=ROLLBACK&from=2020-01-01"), dev, null, 200)).hasSize(3);
    }


    @Test
    @Order(11)
    void theDevAdminSwitchesScreensOffForARoleOrOneUser() throws Exception {
        String dev = login("devadmin", "TestDevAdmin1"), viewer = login("viewer", "TestViewer1"), qc = login("qc", "TestQuality1");
        long viewerId = call(get("/api/auth/me"), viewer, null, 200).get("id").asLong();
        long qcId = call(get("/api/auth/me"), qc, null, 200).get("id").asLong();
        assertThat(call(get("/api/auth/me"), viewer, null, 200).get("screens").toString()).contains("DASHBOARD");

        // Off for every viewer: the screen leaves their list and its API answers 403; other roles are untouched.
        call(put("/api/dev/access/roles/VIEWER"), dev, Map.of("screen", "DASHBOARD", "enabled", false), 200);
        assertThat(call(get("/api/auth/me"), viewer, null, 200).get("screens").toString()).doesNotContain("DASHBOARD");
        call(get("/api/dashboard"), viewer, null, 403);
        call(get("/api/dashboard"), qc, null, 200);

        // A user's own switch wins over the role's.
        JsonNode eff = call(put("/api/dev/access/users/" + viewerId), dev, Map.of("screen", "DASHBOARD", "enabled", true), 200);
        assertThat(eff.get("source").get("DASHBOARD").asText()).isEqualTo("USER_RULE");
        call(get("/api/dashboard"), viewer, null, 200);

        // Recording off for one QC supervisor: they can still open reports from the reports screen.
        call(put("/api/dev/access/users/" + qcId), dev, Map.of("screen", "RICE_ENTRY", "enabled", false), 200);
        long unit = unitId(qc), rm1 = lineId(qc, "RM-1");
        call(put("/api/rice-reports"), qc, riceBody(unit, "2026-11-04", rm1, "09:00", Map.of("mc", 13.0)), 403);
        long report = call(get("/api/reports?type=RICE&from=2026-11-01&to=" + SAMPLE_DAY), qc, null, 200).get(0).get("id").asLong();
        call(get("/api/rice-reports/" + report), qc, null, 200);
        call(put("/api/dev/access/roles/RICE_REPORTS"), dev, Map.of("screen", "DASHBOARD", "enabled", false), 400); // not a role

        // Screens a role never has, and dev admins, cannot be switched.
        call(put("/api/dev/access/roles/VIEWER"), dev, Map.of("screen", "SETTINGS", "enabled", true), 400);
        call(put("/api/dev/access/roles/DEV_ADMIN"), dev, Map.of("screen", "DASHBOARD", "enabled", false), 400);
        call(get("/api/dev/access"), viewer, null, 403);

        // Switches are in the activity log and can be rolled back; clearing returns to normal.
        JsonNode last = call(get("/api/dev/activity?targetType=SCREEN_RULE&from=2020-01-01"), dev, null, 200).get(0);
        call(post("/api/dev/activity/" + last.get("id").asLong() + "/rollback"), dev, null, 200); // qc may record again
        call(put("/api/rice-reports"), qc, riceBody(unit, "2026-11-04", rm1, "09:00", Map.of("mc", 13.0)), 200);
        call(put("/api/dev/access/users/" + viewerId), dev, Map.of("screen", "DASHBOARD"), 200);
        call(get("/api/dashboard"), viewer, null, 403);
        call(put("/api/dev/access/roles/VIEWER"), dev, Map.of("screen", "DASHBOARD"), 200);
        call(get("/api/dashboard"), viewer, null, 200);
        assertThat(call(get("/api/dev/access"), dev, null, 200).get("roles")).isEmpty();
    }

    // ------------------------------------------------------------------ helpers

    @Test
    @Order(12)
    void anAccountMaySignInOnSeveralBrowsersAndSignOutAndInactivityAreEnforcedAndLogged() throws Exception {
        String dev = login("devadmin", "TestDevAdmin1");
        String first = login("viewer", "TestViewer1");

        // A second sign-in to the same account (another browser) works, and the first one keeps working.
        call(post("/api/auth/login"), null, Map.of("username", "viewer", "password", "wrong"), 401);
        String other = call(post("/api/auth/login"), null, Map.of("username", "viewer", "password", "TestViewer1"), 200).get("token").asText();
        call(get("/api/auth/me"), first, null, 200);
        call(get("/api/auth/me"), other, null, 200);

        // Signing out ends only that session on the server: its token stops working, the other browser stays signed in.
        mvc.perform(post("/api/auth/logout").header("Authorization", "Bearer " + first)).andExpect(status().isNoContent());
        call(get("/api/auth/me"), first, null, 401);
        call(get("/api/auth/me"), other, null, 200);
        mvc.perform(post("/api/auth/logout").header("Authorization", "Bearer " + other)).andExpect(status().isNoContent());
        String second = call(post("/api/auth/login"), null, Map.of("username", "viewer", "password", "TestViewer1"), 200).get("token").asText();
        SESSIONS.put("viewer", second);
        assertThat(call(get("/api/auth/me"), second, null, 200).get("idleMinutes").asLong()).isEqualTo(5);

        // Left alone past the time-out: signed out, and another device may sign in.
        sessionRepo.findAll().stream().filter(x -> x.getEndedAt() == null).forEach(x -> {
            x.setLastSeenAt(java.time.LocalDateTime.now().minusMinutes(6));
            sessionRepo.save(x);
        });
        call(get("/api/auth/me"), second, null, 401);
        SESSIONS.remove("devadmin");
        dev = login("devadmin", "TestDevAdmin1");
        String third = login("viewer", "TestViewer1");
        call(get("/api/auth/me"), third, null, 200);
        // An automatic refresh does not keep an idle session alive.
        mvc.perform(get("/api/auth/me").header("Authorization", "Bearer " + third).header("X-Background", "1")).andExpect(status().isOk());

        List<String> actions = new ArrayList<>();
        call(get("/api/dev/activity?actor=viewer&targetType=SESSION&from=2020-01-01"), dev, null, 200).forEach(e -> actions.add(e.get("action").asText()));
        assertThat(actions).contains("LOGIN", "LOGOUT", "AUTO_LOGOUT").doesNotContain("LOGIN_BLOCKED");
        JsonNode logout = call(get("/api/dev/activity?actor=viewer&action=LOGOUT&from=2020-01-01"), dev, null, 200).get(0);
        call(post("/api/dev/activity/" + logout.get("id").asLong() + "/rollback"), dev, null, 409);
    }

    @Test
    @Order(13)
    void onlyTheDevAdminManagesAdminsAndAnOrganizationAlwaysKeepsOne() throws Exception {
        String dev = login("devadmin", "TestDevAdmin1");
        JsonNode created = call(post("/api/dev/orgs"), dev, Map.of("name", "Rules Mills", "adminUsername", "rm.admin", "adminFullName", "Rules Admin"), 201);
        long org = created.get("org").get("id").asLong();
        long firstId = created.get("admin").get("user").get("id").asLong();
        String admin = firstLogin("rm.admin", created.get("admin").get("generatedPassword").asText());

        // An organization's admin adds QC supervisors and viewers only: no support users (any organization), no admins.
        call(post("/api/admin/users"), admin, Map.of("username", "rm.support", "fullName", "Sneaky Support", "role", "SUPPORT"), 400);
        call(post("/api/admin/users"), admin, Map.of("username", "rm.boss", "fullName", "Another Admin", "role", "ADMIN"), 403);
        long rmUnit = call(get("/api/masters"), admin, null, 200).get("units").get(0).get("id").asLong();
        JsonNode clerk = call(post("/api/admin/users"), admin, Map.of("username", "rm.clerk", "fullName", "Clerk", "role", "VIEWER", "unitId", rmUnit), 201);
        long clerkId = clerk.get("user").get("id").asLong();
        call(put("/api/admin/users/" + clerkId), admin, Map.of("fullName", "Clerk", "role", "SUPPORT", "active", true), 400);
        call(put("/api/admin/users/" + clerkId), admin, Map.of("fullName", "Clerk", "role", "ADMIN", "active", true), 403);
        call(put("/api/admin/users/" + clerkId), admin, Map.of("fullName", "Clerk", "role", "QC_SUPERVISOR", "active", true, "unitId", rmUnit), 200);

        // The dev admin adds a second admin; the first admin cannot change, switch off, reset or delete them.
        JsonNode two = callOrg(post("/api/admin/users"), dev, org, Map.of("username", "rm.two", "fullName", "Second Admin", "role", "ADMIN"), 201);
        long twoId = two.get("user").get("id").asLong();
        call(put("/api/admin/users/" + twoId), admin, Map.of("fullName", "Second Admin", "role", "VIEWER", "active", true), 403);
        call(put("/api/admin/users/" + twoId), admin, Map.of("fullName", "Second Admin", "role", "ADMIN", "active", false), 403);
        call(post("/api/admin/users/" + twoId + "/reset-password"), admin, null, 403);
        call(delete("/api/admin/users/" + twoId), admin, null, 403);
        // Nor change their own role.
        call(put("/api/admin/users/" + firstId), admin, Map.of("fullName", "Rules Admin", "role", "VIEWER", "active", true), 409);
        call(put("/api/admin/users/" + firstId), admin, Map.of("fullName", "Rules Admin Renamed", "role", "ADMIN", "active", true), 200);

        // Two dev-admin demotions at the same moment: the organization still keeps an admin.
        java.util.concurrent.CyclicBarrier together = new java.util.concurrent.CyclicBarrier(2);
        java.util.concurrent.ExecutorService pool = java.util.concurrent.Executors.newFixedThreadPool(2);
        List<java.util.concurrent.Future<Integer>> results = new ArrayList<>();
        for (long target : new long[]{firstId, twoId}) {
            String dev0 = dev;
            results.add(pool.submit(() -> {
                together.await();
                return statusOf(put("/api/admin/users/" + target).header("X-Org-Id", String.valueOf(org)), dev0, Map.of("fullName", "Demoted", "role", "VIEWER", "active", true, "unitId", rmUnit));
            }));
        }
        List<Integer> codes = new ArrayList<>();
        for (var f : results) codes.add(f.get());
        pool.shutdown();
        assertThat(codes).containsExactlyInAnyOrder(200, 409);
        long admins = 0;
        for (JsonNode u : callOrg(get("/api/admin/users"), dev, org, null, 200)) if (u.get("role").asText().equals("ADMIN") && u.get("active").asBoolean()) admins++;
        assertThat(admins).isEqualTo(1);
    }

    @Test
    @Order(14)
    void simultaneousEditsOfOneReportNeverFailWithAServerErrorOrOverwriteEachOther() throws Exception {
        String qc = login("qc", "TestQuality1");
        long unit = unitId(qc), rm1 = lineId(qc, "RM-1"), rm2 = lineId(qc, "RM-2");
        String day = LocalDate.now().minusDays(333).toString(); // a day no other test uses

        // Ten people start the same new report at the same moment: one creates it, the rest are told to reload (409).
        int n = 10;
        java.util.concurrent.CyclicBarrier together = new java.util.concurrent.CyclicBarrier(n);
        java.util.concurrent.ExecutorService pool = java.util.concurrent.Executors.newFixedThreadPool(n);
        List<java.util.concurrent.Future<Integer>> results = new ArrayList<>();
        for (int i = 0; i < n; i++) {
            double v = 1 + i / 10.0;
            results.add(pool.submit(() -> {
                together.await();
                return statusOf(put("/api/rice-reports"), qc, riceBody(unit, day, rm1, "09:00", Map.of("finalBroken", v)));
            }));
        }
        List<Integer> codes = new ArrayList<>();
        for (var f : results) codes.add(f.get());
        assertThat(codes).doesNotContain(500);
        assertThat(codes.stream().filter(c -> c == 200).count()).as("codes %s", codes).isEqualTo(1);
        JsonNode report = call(get("/api/rice-reports?unitId=" + unit + "&date=" + day + "&shift=DAY"), qc, null, 200);

        // Ten saves from screens that all loaded the same version: exactly one wins, nobody's work is silently lost.
        long version = report.get("version").asLong();
        CyclicBarrierHolder.reset(n);
        results.clear();
        for (int i = 0; i < n; i++) {
            Map<String, Object> body = riceBody(unit, day, i % 2 == 0 ? rm1 : rm2, "12:00", Map.of("finalBroken", 2 + i / 10.0));
            body.put("version", version);
            results.add(pool.submit(() -> {
                CyclicBarrierHolder.barrier.await();
                return statusOf(put("/api/rice-reports"), qc, body);
            }));
        }
        codes.clear();
        for (var f : results) codes.add(f.get());
        assertThat(codes).doesNotContain(500);
        assertThat(codes.stream().filter(c -> c == 200).count()).as("codes %s", codes).isEqualTo(1);

        // Five submits at once: one submits, the others are told it is already locked.
        long id = report.get("id").asLong();
        CyclicBarrierHolder.reset(5);
        results.clear();
        for (int i = 0; i < 5; i++) results.add(pool.submit(() -> {
            CyclicBarrierHolder.barrier.await();
            return statusOf(post("/api/rice-reports/" + id + "/submit"), qc, null);
        }));
        codes.clear();
        for (var f : results) codes.add(f.get());
        pool.shutdown();
        assertThat(codes).containsExactlyInAnyOrder(200, 409, 409, 409, 409);
    }

    @Test
    @Order(15)
    void everyFormRejectsBadCharactersAndNumbers() throws Exception {
        String admin = login("admin", "TestAdmin1"), qc = login("qc", "TestQuality1");
        long unit = unitId(qc), pb1 = lineId(qc, "PB-1"), rm1 = lineId(qc, "RM-1");
        String day = LocalDate.now().minusDays(21).toString();
        call(post("/api/admin/users"), admin, Map.of("username", "bad.name", "fullName", "R@vi <b>", "role", "VIEWER"), 400);
        call(post("/api/admin/users"), admin, Map.of("username", "bad.name", "fullName", "R", "role", "VIEWER"), 400);
        String dev = login("devadmin", "TestDevAdmin1");
        callOrg(post("/api/catalog/units"), dev, 1, Map.of("name", "Unit; drop"), 400);
        callOrg(post("/api/catalog/lines"), dev, 1, Map.of("unitId", unit, "code", "RM 9!", "lineType", "RICE"), 400);
        callOrg(post("/api/catalog/lines"), dev, 1, Map.of("unitId", unit, "code", "MMMMMM33M", "lineType", "RICE"), 400); // at most 8 characters
        call(post("/api/admin/lookups"), admin, Map.of("kind", "OPERATOR", "name", "<script>"), 400);
        call(put("/api/admin/limits"), admin, Map.of("reportType", "RICE", "parameter", "finalBroken", "maxValue", -1), 400);
        call(put("/api/admin/limits"), admin, Map.of("reportType", "RICE", "parameter", "finalBroken", "maxValue", 5000), 400);
        call(put("/api/rice-reports"), qc, riceBody(unit, day, rm1, "09:00", Map.of("finalBroken", -1)), 400);
        call(put("/api/rice-reports"), qc, riceBody(unit, day, rm1, "09:00", Map.of("finalBroken", "12a")), 400);
        call(put("/api/rice-reports"), qc, riceBody(unit, day, rm1, "09:00", Map.of("finalBroken", 1.234)), 400);
        Map<String, Object> bad = new HashMap<>(row("09:00", "1;DROP", Map.of("mc", 12)));
        call(put("/api/dryer-reports"), qc, Map.of("unitId", unit, "reportDate", day, "sections", List.of(Map.of("lineId", pb1, "rows", List.of(bad)))), 400);
        bad = new HashMap<>(row("09:00", "1", Map.of("mc", 12)));
        bad.put("remarks", "<img src=x>");
        call(put("/api/dryer-reports"), qc, Map.of("unitId", unit, "reportDate", day, "sections", List.of(Map.of("lineId", pb1, "rows", List.of(bad)))), 400);
        // Times: only real times of day as HH:mm (00:00 to 23:59), on both reports; nothing is saved otherwise.
        for (String time : List.of("44:44", "24:00", "23:60", "9:30", "0930", "12:5", "", "ab:cd")) {
            call(put("/api/rice-reports"), qc, riceBody(unit, day, rm1, time, Map.of("mc", 13)), 400);
            call(put("/api/dryer-reports"), qc, Map.of("unitId", unit, "reportDate", day, "sections", List.of(Map.of("lineId", pb1, "rows", List.of(row(time, "1", Map.of("mc", 12)))))), 400);
        }
        call(get("/api/rice-reports?unitId=" + unit + "&date=" + day + "&shift=DAY"), qc, null, 204); // still no report (204 = none)
        call(get("/api/dryer-reports?unitId=" + unit + "&date=" + day), qc, null, 204);
    }

    @Test
    @Order(16)
    void sampleCollectorsRecordTrucksAndHandSamplesInAtTheLab() throws Exception {
        String admin = login("admin", "TestAdmin1"), qc = login("qc", "TestQuality1"), viewer = login("viewer", "TestViewer1");
        long unit = unitId(admin);

        // An organization's admin adds a sample collector, who sees only the two sample screens.
        JsonNode made = call(post("/api/admin/users"), admin, Map.of("username", "gate.ravi", "fullName", "Ravi Gate", "role", "SAMPLE_COLLECTOR", "unitId", unit), 201);
        String ravi = firstLogin("gate.ravi", made.get("generatedPassword").asText());
        assertThat(call(get("/api/auth/me"), ravi, null, 200).get("screens").toString()).contains("SAMPLE_COLLECTION", "SAMPLES").doesNotContain("DASHBOARD", "RICE_ENTRY");
        call(get("/api/dashboard"), ravi, null, 403);
        call(get("/api/reports"), ravi, null, 403);
        call(put("/api/rice-reports"), ravi, riceBody(unit, LocalDate.now().minusDays(2).toString(), lineId(admin, "RM-1"), "09:00", Map.of("mc", 13)), 403);

        // Truck numbers: tidied up; letters, digits, spaces and dashes only, and a real number.
        JsonNode first = call(post("/api/samples"), ravi, Map.of("unitId", unit, "truckNumber", " ap 39  ta-1234 "), 201);
        assertThat(first.get("truckNumber").asText()).isEqualTo("AP 39 TA-1234");
        assertThat(first.get("repeatNo").asInt()).isEqualTo(1);
        assertThat(first.get("collectedByName").asText()).isEqualTo("Ravi Gate");
        call(post("/api/samples"), ravi, Map.of("unitId", unit, "truckNumber", "AP@39<b>"), 400);
        call(post("/api/samples"), ravi, Map.of("unitId", unit, "truckNumber", "ABCDEF"), 400);
        // Not a registration number: unknown state code, too many digits, no RTO number, all-zero number, no state at all.
        for (String bad : new String[]{"XX 39 TA 1234", "AP 39 TA 12345", "AP TA 1234", "AP 39 TA 0000", "1234 5678"}) {
            JsonNode refused = call(post("/api/samples"), ravi, Map.of("unitId", unit, "truckNumber", bad), 400);
            assertThat(refused.toString()).as(bad).contains("valid vehicle number");
        }
        call(post("/api/samples"), ravi, Map.of("unitId", unit, "truckNumber", ""), 400);
        call(post("/api/samples"), viewer, Map.of("unitId", unit, "truckNumber", "AP 39 TA 9999"), 403);

        // The same truck again today (written differently): a warning naming who collected it and when; nothing saved.
        JsonNode warning = call(post("/api/samples"), qc, Map.of("unitId", unit, "truckNumber", "AP39TA1234"), 409);
        assertThat(warning.get("code").asText()).isEqualTo("SAMPLE_ALREADY_COLLECTED");
        assertThat(warning.get("error").asText()).contains("already collected today by Ravi Gate (gate.ravi) at");
        assertThat(warning.get("error").asText()).containsPattern(" at \\d{1,2}:\\d{2} (AM|PM)"); // 12-hour time in messages
        assertThat(warning.get("earlier")).hasSize(1);
        assertThat(call(get("/api/samples"), qc, null, 200)).hasSize(1);
        // The second person may still record it.
        JsonNode second = call(post("/api/samples"), qc, Map.of("unitId", unit, "truckNumber", "AP39TA1234", "confirmRepeat", true), 201);
        assertThat(second.get("repeatNo").asInt()).isEqualTo(2);
        assertThat(second.get("truckNumber").asText()).isEqualTo("AP 39 TA-1234"); // the day's first spelling
        JsonNode list = call(get("/api/samples"), viewer, null, 200);
        assertThat(list).hasSize(2);
        assertThat(list.get(0).get("id").asLong()).isEqualTo(second.get("id").asLong()); // newest first

        // Handed in at the lab, once.
        long firstId = first.get("id").asLong(), secondId = second.get("id").asLong();
        call(post("/api/samples/" + firstId + "/lab"), viewer, null, 403);
        JsonNode atLab = call(post("/api/samples/" + firstId + "/lab"), ravi, null, 200);
        assertThat(atLab.get("labSubmittedBy").asText()).isEqualTo("gate.ravi");
        assertThat(call(post("/api/samples/" + firstId + "/lab"), qc, null, 409).get("error").asText()).contains("already marked as submitted at the lab by Ravi Gate");

        // Removing: a collector only their own and only before the lab; at the lab only an admin.
        call(delete("/api/samples/" + secondId), ravi, null, 403);
        call(delete("/api/samples/" + firstId), ravi, null, 403);
        call(delete("/api/samples/" + firstId), qc, null, 403);

        // Two people record the same new truck at the same instant: one is recorded, the other is warned.
        java.util.concurrent.CyclicBarrier together = new java.util.concurrent.CyclicBarrier(2);
        java.util.concurrent.ExecutorService pool = java.util.concurrent.Executors.newFixedThreadPool(2);
        List<java.util.concurrent.Future<Integer>> results = new ArrayList<>();
        for (String token : List.of(ravi, qc)) results.add(pool.submit(() -> {
            together.await();
            return statusOf(post("/api/samples"), token, Map.of("unitId", unit, "truckNumber", "TS 07 UB 4321"));
        }));
        List<Integer> codes = new ArrayList<>();
        for (var f : results) codes.add(f.get());
        pool.shutdown();
        assertThat(codes).containsExactlyInAnyOrder(201, 409);

        // The dev admin sees it all and can roll the lab hand-in back.
        String dev = login("devadmin", "TestDevAdmin1");
        JsonNode log = call(get("/api/dev/activity?targetType=SAMPLE&from=2020-01-01"), dev, null, 200);
        List<String> actions = new ArrayList<>();
        log.forEach(e -> actions.add(e.get("action").asText()));
        assertThat(actions).contains("COLLECT", "LAB_SUBMIT");
        long labEntry = -1;
        for (JsonNode e : log) if (e.get("action").asText().equals("LAB_SUBMIT")) labEntry = e.get("id").asLong();
        call(post("/api/dev/activity/" + labEntry + "/rollback"), dev, null, 200);
        JsonNode back = call(get("/api/samples"), qc, null, 200);
        for (JsonNode x : back) if (x.get("id").asLong() == firstId) assertThat(x.get("labSubmittedAt").isNull()).isTrue();
        call(delete("/api/samples/" + firstId), ravi, null, 204); // back before the lab: the collector may remove it

        // Several samples handed in at the lab together, all at the same time.
        long a = call(post("/api/samples"), ravi, Map.of("unitId", unit, "truckNumber", "KA 01 AB 1111"), 201).get("id").asLong();
        long b = call(post("/api/samples"), ravi, Map.of("unitId", unit, "truckNumber", "KA 01 AB 2222"), 201).get("id").asLong();
        long c = call(post("/api/samples"), ravi, Map.of("unitId", unit, "truckNumber", "KA 01 AB 3333"), 201).get("id").asLong();
        call(post("/api/samples/lab"), viewer, Map.of("ids", List.of(a, b)), 403);
        call(post("/api/samples/lab"), ravi, Map.of("ids", List.of()), 400);
        call(post("/api/samples/lab"), ravi, Map.of("ids", java.util.stream.LongStream.rangeClosed(1, 101).boxed().toList()), 400);
        // An unknown sample fails the whole hand-in: nothing is marked.
        call(post("/api/samples/lab"), ravi, Map.of("ids", List.of(a, 99_999_999L)), 404);
        for (JsonNode x : call(get("/api/samples"), qc, null, 200)) if (x.get("id").asLong() == a) assertThat(x.get("labSubmittedAt").isNull()).isTrue();
        JsonNode together2 = call(post("/api/samples/lab"), ravi, Map.of("ids", List.of(b, a, a)), 200);
        assertThat(together2.get("submitted")).hasSize(2);
        assertThat(together2.get("alreadyAtLab")).isEmpty();
        assertThat(together2.get("submitted").get(0).get("labSubmittedAt").asText()).isEqualTo(together2.get("submitted").get(1).get("labSubmittedAt").asText());
        // One already at the lab is left as it was and listed separately; the rest are marked.
        JsonNode mixed = call(post("/api/samples/lab"), qc, Map.of("ids", List.of(a, c)), 200);
        assertThat(mixed.get("submitted")).hasSize(1);
        assertThat(mixed.get("submitted").get(0).get("id").asLong()).isEqualTo(c);
        assertThat(mixed.get("alreadyAtLab").get(0).get("labSubmittedBy").asText()).isEqualTo("gate.ravi");
    }

    @Test
    @Order(17)
    void theTurnaroundReportShowsTimeToLabWithDateFiltersAndPages() throws Exception {
        String admin = login("admin", "TestAdmin1"), qc = login("qc", "TestQuality1");
        long unit = unitId(admin);
        LocalDate today = com.pafpl.qc.config.AppTime.today();
        java.time.LocalDateTime noon = today.atTime(12, 0);
        // Known times: today 30 min and 90 min to the lab, plus one still waiting; yesterday 10 min; 8 days ago 60 min.
        Object[][] made = {{today, noon, 30L}, {today, noon.plusMinutes(5), 90L}, {today, noon.plusMinutes(10), null},
                           {today.minusDays(1), noon.minusDays(1), 10L}, {today.minusDays(8), noon.minusDays(8), 60L}};
        int n = 0;
        for (Object[] m : made) {
            com.pafpl.qc.entity.TruckSample x = new com.pafpl.qc.entity.TruckSample();
            x.setOrgId(1L); x.setUnitId(unit); x.setSampleDate((LocalDate) m[0]);
            x.setTruckNumber("ZZ 01 T " + (1000 + n)); x.setTruckKey("ZZ01T" + (1000 + n)); n++;
            x.setCollectedBy("qc"); x.setCollectedByName("QC Supervisor"); x.setCollectedAt((java.time.LocalDateTime) m[1]);
            if (m[2] != null) {
                x.setLabSubmittedBy("qc"); x.setLabSubmittedByName("QC Supervisor");
                x.setLabSubmittedAt(((java.time.LocalDateTime) m[1]).plusMinutes((Long) m[2]));
            }
            sampleRepo.save(x);
        }
        String base = "/api/samples/report?truck=zz-01&";

        // Only admins (and support / dev admin) open the report.
        call(get(base), qc, null, 403);

        // Today: three samples, two at the lab (30 and 90 min: average 60), one waiting.
        JsonNode r = call(get(base + "from=" + today + "&to=" + today), admin, null, 200);
        assertThat(r.get("summary").get("samples").asLong()).isEqualTo(3);
        assertThat(r.get("summary").get("atLab").asLong()).isEqualTo(2);
        assertThat(r.get("summary").get("waiting").asLong()).isEqualTo(1);
        assertThat(r.get("summary").get("averageMinutes").asLong()).isEqualTo(60);
        assertThat(r.get("summary").get("longestMinutes").asLong()).isEqualTo(90);
        assertThat(r.get("rows").get(0).get("sample").get("truckNumber").asText()).isEqualTo("ZZ 01 T 1002"); // newest first
        assertThat(r.get("rows").get(0).get("minutesToLab").isNull()).isTrue();
        assertThat(r.get("rows").get(0).get("waitingMinutes").asLong()).isGreaterThanOrEqualTo(0);
        assertThat(r.get("rows").get(1).get("minutesToLab").asLong()).isEqualTo(90);

        // Yesterday only; last 7 days (today + yesterday); last 30 days (all five).
        assertThat(call(get(base + "from=" + today.minusDays(1) + "&to=" + today.minusDays(1)), admin, null, 200).get("summary").get("averageMinutes").asLong()).isEqualTo(10);
        assertThat(call(get(base + "from=" + today.minusDays(6) + "&to=" + today), admin, null, 200).get("totalRows").asLong()).isEqualTo(4);
        JsonNode month = call(get(base + "from=" + today.minusDays(29) + "&to=" + today), admin, null, 200);
        assertThat(month.get("totalRows").asLong()).isEqualTo(5);
        assertThat(month.get("summary").get("medianMinutes").asLong()).isEqualTo(45); // 10, 30, 60, 90

        // Filters: waiting only, at the lab only.
        assertThat(call(get(base + "from=" + today.minusDays(29) + "&to=" + today + "&status=WAITING"), admin, null, 200).get("totalRows").asLong()).isEqualTo(1);
        assertThat(call(get(base + "from=" + today.minusDays(29) + "&to=" + today + "&status=AT_LAB"), admin, null, 200).get("totalRows").asLong()).isEqualTo(4);

        // Pages of two: three pages; the last holds one row; totals still cover all five.
        JsonNode p3 = call(get(base + "from=" + today.minusDays(29) + "&to=" + today + "&size=2&page=2"), admin, null, 200);
        assertThat(p3.get("totalPages").asInt()).isEqualTo(3);
        assertThat(p3.get("rows")).hasSize(1);
        assertThat(p3.get("rows").get(0).get("sample").get("truckNumber").asText()).isEqualTo("ZZ 01 T 1004");
        assertThat(p3.get("summary").get("samples").asLong()).isEqualTo(5);

        // Bad input is refused.
        call(get(base + "from=" + today + "&to=" + today.minusDays(1)), admin, null, 400);
        call(get(base + "from=" + today.minusDays(400) + "&to=" + today), admin, null, 400);
        call(get(base + "size=500"), admin, null, 400);
        call(get(base + "status=LOST"), admin, null, 400);
        call(get("/api/samples/report?truck=" + java.net.URLEncoder.encode("1;drop", java.nio.charset.StandardCharsets.UTF_8)), admin, null, 400);
    }

    /** A barrier the concurrent steps of one test can share (re-created for each burst). */
    private static final class CyclicBarrierHolder {
        static java.util.concurrent.CyclicBarrier barrier;
        static void reset(int parties) { barrier = new java.util.concurrent.CyclicBarrier(parties); }
    }

    @Test
    @Order(18)
    void supportKeepsVarietiesAndSampleSourcesAndReadingsRecordWhereTheSampleCameFrom() throws Exception {
        String dev = login("devadmin", "TestDevAdmin1"), admin = login("admin", "TestAdmin1"), qc = login("qc", "TestQuality1");
        long org = 1;
        JsonNode created = call(post("/api/dev/staff"), dev, Map.of("username", "catalog.help", "fullName", "Catalog Help", "role", "SUPPORT"), 201);
        String support = firstLogin("catalog.help", created.get("generatedPassword").asText());

        // Varieties: support, the dev admin and the org admin (through the variety list, not the pick-list call); not QC.
        call(post("/api/admin/lookups"), admin, Map.of("kind", "VARIETY", "name", "BPT"), 400);
        call(post("/api/catalog/varieties"), admin, Map.of("name", "Admin Variety"), 201);
        call(post("/api/catalog/varieties"), qc, Map.of("name", "BPT"), 403);
        JsonNode bpt = callOrg(post("/api/catalog/varieties"), support, org, Map.of("name", " bpt "), 201);
        assertThat(bpt.get("name").asText()).isEqualTo("BPT");
        assertThat(bpt.get("kind").asText()).isEqualTo("VARIETY");
        callOrg(post("/api/catalog/varieties"), support, org, Map.of("name", "BPT"), 409);
        long bptId = bpt.get("id").asLong();
        call(put("/api/admin/lookups/" + bptId), admin, Map.of("kind", "OPERATOR", "name", "BPT", "active", false), 400);
        assertThat(callOrg(put("/api/catalog/varieties/" + bptId), support, org, Map.of("name", "BPT", "active", false), 200).get("active").asBoolean()).isFalse();
        callOrg(put("/api/catalog/varieties/" + bptId), dev, org, Map.of("name", "BPT", "active", true), 200);

        // Sources: only for sections 3 and 4 readings; names are tidied; no duplicates.
        callOrg(post("/api/catalog/sources"), support, org, Map.of("parameter", "mc", "name", "A"), 400);
        callOrg(post("/api/catalog/sources"), support, org, Map.of("parameter", "nope", "name", "A"), 400);
        call(post("/api/catalog/sources"), qc, Map.of("parameter", "vta1Broken", "name", "A"), 403);
        long a = callOrg(post("/api/catalog/sources"), support, org, Map.of("parameter", "vta1Broken", "name", "machine a", "sortOrder", 1), 201).get("id").asLong();
        callOrg(post("/api/catalog/sources"), support, org, Map.of("parameter", "vta1Broken", "name", "MACHINE B", "sortOrder", 2), 201);
        long c = callOrg(post("/api/catalog/sources"), support, org, Map.of("parameter", "vta1Broken", "name", "Machine C", "sortOrder", 3), 201).get("id").asLong();
        callOrg(post("/api/catalog/sources"), support, org, Map.of("parameter", "vta1Broken", "name", "machine a"), 409);
        callOrg(put("/api/catalog/sources/" + a), support, org, Map.of("parameter", "vta1Broken", "name", "Machine Z"), 400); // no renames
        JsonNode masters = call(get("/api/masters"), qc, null, 200);
        assertThat(masters.get("sources").toString()).contains("MACHINE A", "MACHINE B", "MACHINE C");
        assertThat(masters.get("riceParams").get(1).get("sourced").asBoolean()).isTrue();
        assertThat(masters.get("riceParams").get(12).get("sourced").asBoolean()).isFalse(); // mc

        long unit = unitId(qc), rm2 = lineId(qc, "RM-2");
        String day = LocalDate.now().minusDays(2).toString();
        Map<String, Object> body = riceBody(unit, day, rm2, "09:00", Map.of("vta1Broken", 5.1, "mc", 13));
        List<Object> readings = (List<Object>) ((Map<String, Object>) ((List<Object>) body.get("lines")).get(0)).get("readings");

        // Bad choices are refused: empty, unknown source, a parameter without sources.
        readings.set(0, Map.of("time", "09:00", "values", Map.of("vta1Broken", 5.1), "sources", Map.of("vta1Broken", List.of())));
        call(put("/api/rice-reports"), qc, body, 400);
        readings.set(0, Map.of("time", "09:00", "values", Map.of("vta1Broken", 5.1), "sources", Map.of("vta1Broken", List.of("MACHINE X"))));
        call(put("/api/rice-reports"), qc, body, 400);
        readings.set(0, Map.of("time", "09:00", "values", Map.of("mc", 13), "sources", Map.of("mc", List.of("MACHINE A"))));
        call(put("/api/rice-reports"), qc, body, 400);

        // Not mixed: only A and C (in list order, names as in the list). All sources picked = mixed (not stored).
        readings.set(0, Map.of("time", "09:00", "values", Map.of("vta1Broken", 5.1, "mc", 13), "sources", Map.of("vta1Broken", List.of("machine c", "MACHINE A"))));
        readings.add(Map.of("time", "12:00", "values", Map.of("vta1Broken", 5.3), "sources", Map.of("vta1Broken", List.of("MACHINE A", "MACHINE B", "MACHINE C"))));
        JsonNode saved = call(put("/api/rice-reports"), qc, body, 200);
        JsonNode r = saved.get("lines").get(0).get("readings");
        assertThat(r.get(0).get("sources").get("vta1Broken").toString()).isEqualTo("[\"MACHINE A\",\"MACHINE C\"]");
        assertThat(r.get(1).has("sources")).isFalse();

        // A source switched off: picking the ones still on is "mixed"; old readings naming it stay valid.
        callOrg(put("/api/catalog/sources/" + c), support, org, Map.of("parameter", "vta1Broken", "name", "MACHINE C", "active", false), 200);
        readings.set(1, Map.of("time", "12:00", "values", Map.of("vta1Broken", 5.3), "sources", Map.of("vta1Broken", List.of("MACHINE A", "MACHINE B"))));
        body.put("version", saved.get("version").asLong());
        firstLine(body).put("version", saved.get("lines").get(0).get("version").asLong());
        saved = call(put("/api/rice-reports"), qc, body, 200);
        r = saved.get("lines").get(0).get("readings");
        assertThat(r.get(0).get("sources").get("vta1Broken")).hasSize(2);
        assertThat(r.get(1).has("sources")).isFalse();

        // The Excel sheet lists where the not-mixed sample came from.
        byte[] xlsx = mvc.perform(get("/api/rice-reports/" + saved.get("id").asLong() + "/export.xlsx").header("Authorization", "Bearer " + qc))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsByteArray();
        StringBuilder text = new StringBuilder();
        try (Workbook wb = new XSSFWorkbook(new ByteArrayInputStream(xlsx))) {
            for (org.apache.poi.ss.usermodel.Row row : wb.getSheetAt(0)) for (org.apache.poi.ss.usermodel.Cell cell : row) text.append(cell.toString()).append('|');
        }
        assertThat(text.toString()).contains("|Source||MACHINE A, MACHINE C|", "|Source||Mixed|").doesNotContain("SAMPLES NOT MIXED");

        // Source changes are in the activity log and can be rolled back.
        JsonNode log = call(get("/api/dev/activity?targetType=SOURCE"), dev, null, 200);
        assertThat(log.toString()).contains("Switched off source MACHINE C");
    }

    private int statusOf(MockHttpServletRequestBuilder req, String token, Object body) throws Exception {
        if (token != null) req.header("Authorization", "Bearer " + token);
        if (body != null) req.contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(body));
        return mvc.perform(req).andReturn().getResponse().getStatus();
    }

    @Test
    @Order(19)
    void usersBelowYouAreAssignedToAUnitAndRiceMillsAndEachMillIsSubmittedOnItsOwn() throws Exception {
        String dev = login("devadmin", "TestDevAdmin1"), admin = login("admin", "TestAdmin1");
        long org = 1, unit = unitId(admin);
        long rm1 = lineId(admin, "RM-1"), rm2 = lineId(admin, "RM-2"), pb1 = lineId(admin, "PB-1"), pb2 = lineId(admin, "PB-2");

        // Support adds admins and anyone below; an admin only QC supervisors, viewers and sample collectors.
        JsonNode staff = call(post("/api/dev/staff"), dev, Map.of("username", "unit.desk", "fullName", "Unit Desk", "role", "SUPPORT"), 201);
        String support = firstLogin("unit.desk", staff.get("generatedPassword").asText());
        JsonNode newAdmin = callOrg(post("/api/admin/users"), support, org, Map.of("username", "unit.admin", "fullName", "Unit Admin", "role", "ADMIN"), 201);
        assertThat(newAdmin.get("user").get("unitId").isNull()).isTrue(); // admins work across the organization
        callOrg(post("/api/admin/users"), support, org, Map.of("username", "unit.sup", "fullName", "Another Support", "role", "SUPPORT"), 400);
        call(post("/api/admin/users"), admin, Map.of("username", "unit.boss", "fullName", "Boss", "role", "ADMIN"), 403);

        // A QC supervisor limited to RM-1 and PB-1, another to RM-2; lines must be in the chosen unit.
        call(post("/api/admin/users"), admin, Map.of("username", "mill.one", "fullName", "Mill One", "role", "QC_SUPERVISOR", "unitId", unit, "allLines", false), 400);
        call(post("/api/admin/users"), admin, Map.of("username", "mill.one", "fullName", "Mill One", "role", "QC_SUPERVISOR"), 400);
        JsonNode one = call(post("/api/admin/users"), admin, Map.of("username", "mill.one", "fullName", "Mill One", "role", "QC_SUPERVISOR",
                "unitId", unit, "allLines", false, "lineIds", List.of(rm1, pb1)), 201);
        assertThat(one.get("user").get("lineIds")).hasSize(2);
        JsonNode two = callOrg(post("/api/admin/users"), support, org, Map.of("username", "mill.two", "fullName", "Mill Two", "role", "QC_SUPERVISOR",
                "unitId", unit, "allLines", false, "lineIds", List.of(rm2)), 201);
        String qc1 = firstLogin("mill.one", one.get("generatedPassword").asText());
        String qc2 = firstLogin("mill.two", two.get("generatedPassword").asText());

        // Each sees only the unit and lines given to them.
        JsonNode m1 = call(get("/api/masters"), qc1, null, 200);
        assertThat(m1.get("units")).hasSize(1);
        List<String> codes = new ArrayList<>();
        m1.get("lines").forEach(l -> codes.add(l.get("code").asText()));
        assertThat(codes).containsExactlyInAnyOrder("RM-1", "PB-1");

        // Both record the same report at the same time, each on their own rice mill: neither blocks the other.
        String day = LocalDate.now().minusDays(40).toString();
        call(put("/api/rice-reports"), qc1, riceBody(unit, day, rm2, "09:00", Map.of("mc", 13)), 404); // not theirs
        JsonNode a = call(put("/api/rice-reports"), qc1, riceBody(unit, day, rm1, "09:00", Map.of("mc", 13.1)), 200);
        Map<String, Object> bodyTwo = riceBody(unit, day, rm2, "09:00", Map.of("mc", 15.9)); // out of limit
        bodyTwo.put("version", a.get("version").asLong());
        JsonNode b = call(put("/api/rice-reports"), qc2, bodyTwo, 200);
        assertThat(b.get("lines")).hasSize(1);                     // qc2 sees only RM-2
        assertThat(b.get("lines").get(0).get("lineCode").asText()).isEqualTo("RM-2");
        Map<String, Object> again = riceBody(unit, day, rm1, "12:00", Map.of("mc", 13.3));
        again.put("version", a.get("version").asLong());           // an older report version is fine: RM-1 itself did not change
        firstLine(again).put("version", a.get("lines").get(0).get("version").asLong());
        call(put("/api/rice-reports"), qc1, again, 200);
        long id = a.get("id").asLong();
        JsonNode full = call(get("/api/rice-reports/" + id), admin, null, 200);
        assertThat(full.get("lines")).hasSize(2);
        assertThat(full.get("lines").get(0).get("readings").get(0).get("time").asText()).isEqualTo("12:00"); // RM-1 replaced by the second save
        JsonNode mine = call(get("/api/rice-reports/" + id), qc1, null, 200);
        assertThat(mine.get("lines")).hasSize(1);
        assertThat(mine.get("outOfLimitCount").asInt()).isZero();  // RM-2's reading is not theirs to count
        assertThat(full.get("outOfLimitCount").asInt()).isEqualTo(1);
        JsonNode listed = call(get("/api/reports?type=RICE&from=" + day + "&to=" + day), qc1, null, 200);
        assertThat(listed).hasSize(1);
        assertThat(listed.get(0).get("lineCount").asInt()).isEqualTo(1);

        // Each submits their own mill; the report is submitted once both are. Reopening one mill reopens only that one.
        JsonNode s1 = call(post("/api/rice-reports/" + id + "/submit"), qc1, null, 200);
        assertThat(s1.get("status").asText()).isEqualTo("SUBMITTED");   // all of qc1's lines
        assertThat(call(get("/api/rice-reports/" + id), admin, null, 200).get("status").asText()).isEqualTo("DRAFT");
        call(post("/api/rice-reports/" + id + "/submit"), qc1, null, 409);
        call(post("/api/rice-reports/" + id + "/submit"), qc1, Map.of("lineIds", List.of(rm2)), 404);
        call(post("/api/rice-reports/" + id + "/submit"), qc2, Map.of("lineIds", List.of(rm2)), 200);
        assertThat(call(get("/api/rice-reports/" + id), admin, null, 200).get("status").asText()).isEqualTo("SUBMITTED");
        JsonNode reopened = call(post("/api/rice-reports/" + id + "/reopen"), admin, Map.of("lineIds", List.of(rm2)), 200);
        assertThat(reopened.get("status").asText()).isEqualTo("DRAFT");
        assertThat(reopened.get("lines").get(0).get("state").get("status").asText()).isEqualTo("SUBMITTED"); // RM-1 stays locked
        assertThat(reopened.get("lines").get(1).get("state").get("status").asText()).isEqualTo("DRAFT");

        // Deleting by someone limited to some mills clears only theirs.
        call(delete("/api/rice-reports/" + id), qc2, null, 204);
        JsonNode left = call(get("/api/rice-reports/" + id), admin, null, 200);
        assertThat(left.get("lines")).hasSize(1);
        assertThat(left.get("status").asText()).isEqualTo("SUBMITTED");

        // Paraboil works the same way per dryer line.
        call(put("/api/dryer-reports"), qc1, Map.of("unitId", unit, "reportDate", day, "sections", List.of(Map.of("lineId", pb2, "rows", List.of(row("09:00", "7", Map.of("mc", 12)))))), 404);
        JsonNode d = call(put("/api/dryer-reports"), qc1, Map.of("unitId", unit, "reportDate", day, "sections", List.of(Map.of("lineId", pb1, "rows", List.of(row("09:00", "7", Map.of("mc", 12)))))), 200);
        JsonNode d2 = call(put("/api/dryer-reports"), admin, Map.of("unitId", unit, "reportDate", day, "version", d.get("version").asLong(),
                "sections", List.of(Map.of("lineId", pb2, "rows", List.of(row("10:00", "8", Map.of("mc", 12.5)))))), 200);
        assertThat(d2.get("sections")).hasSize(2);
        assertThat(call(get("/api/dryer-reports/" + d.get("id").asLong()), qc1, null, 200).get("sections")).hasSize(1);
        call(post("/api/dryer-reports/" + d.get("id").asLong() + "/submit"), qc1, null, 200);
        assertThat(call(get("/api/dryer-reports/" + d.get("id").asLong()), admin, null, 200).get("status").asText()).isEqualTo("DRAFT");

        // A new assignment applies at once; admins cannot change admins, support can.
        long oneId = one.get("user").get("id").asLong();
        call(put("/api/admin/users/" + oneId), admin, Map.of("fullName", "Mill One", "role", "QC_SUPERVISOR", "active", true, "unitId", unit, "allLines", false, "lineIds", List.of(rm2)), 200);
        call(get("/api/rice-reports/" + id), qc1, null, 200);
        assertThat(call(get("/api/masters"), qc1, null, 200).get("lines").get(0).get("code").asText()).isEqualTo("RM-2");
        long newAdminId = newAdmin.get("user").get("id").asLong();
        call(put("/api/admin/users/" + newAdminId), admin, Map.of("fullName", "Unit Admin", "role", "VIEWER", "active", true, "unitId", unit), 403);
        callOrg(put("/api/admin/users/" + newAdminId), support, org, Map.of("fullName", "Unit Admin", "role", "VIEWER", "active", true, "unitId", unit), 200);
        callOrg(delete("/api/admin/users/" + newAdminId), support, org, null, 204);

        // Units and lines: support adds them, and so can the organization's admin.
        JsonNode u2 = callOrg(post("/api/catalog/units"), support, org, Map.of("name", "Unit 2"), 201);
        callOrg(post("/api/catalog/lines"), support, org, Map.of("unitId", u2.get("id").asLong(), "code", "RM-1", "lineType", "RICE"), 201);
        call(put("/api/catalog/units/" + u2.get("id").asLong()), admin, Map.of("name", "Unit Two"), 200);
        // A user of unit 1 does not see unit 2 at all.
        call(get("/api/rice-reports?unitId=" + u2.get("id").asLong() + "&date=" + day + "&shift=DAY"), qc1, null, 404);
    }

    @Test
    @Order(22)
    void adminsSetTheReadingTimesAndAReportCanLeaveOneOut() throws Exception {
        String admin = login("admin", "TestAdmin1"), qc = login("qc", "TestQuality1"), viewer = login("viewer", "TestViewer1");
        JsonNode masters = call(get("/api/masters"), qc, null, 200);
        assertThat(masters.get("riceTimes").toString()).isEqualTo("[\"09:00\",\"12:00\",\"15:00\",\"18:00\"]");
        assertThat(masters.get("riceNightTimes").toString()).isEqualTo("[\"21:00\",\"00:00\",\"03:00\",\"06:00\"]");

        // Admins only; the times are checked and put in shift order (night: evening before morning).
        call(put("/api/admin/rice-times"), qc, Map.of("dayTimes", List.of("09:00"), "nightTimes", List.of("21:00")), 403);
        call(put("/api/admin/rice-times"), admin, Map.of("dayTimes", List.of("44:44"), "nightTimes", List.of("21:00")), 400);
        call(put("/api/admin/rice-times"), admin, Map.of("dayTimes", List.of(), "nightTimes", List.of("21:00")), 400);
        call(put("/api/admin/rice-times"), admin, Map.of("dayTimes", List.of("09:00", "09:00"), "nightTimes", List.of("21:00")), 400);
        JsonNode set = call(put("/api/admin/rice-times"), admin, Map.of("dayTimes", List.of("16:00", "08:00", "12:00"), "nightTimes", List.of("02:00", "22:00")), 200);
        assertThat(set.get("dayTimes").toString()).isEqualTo("[\"08:00\",\"12:00\",\"16:00\"]");
        assertThat(set.get("nightTimes").toString()).isEqualTo("[\"22:00\",\"02:00\"]");
        masters = call(get("/api/masters"), viewer, null, 200);
        assertThat(masters.get("riceTimes").toString()).isEqualTo("[\"08:00\",\"12:00\",\"16:00\"]");

        // A report leaves out a standard time; kept on the report, and checked.
        long rm1 = lineId(admin, "RM-1"), unit = -1;
        for (JsonNode l : call(get("/api/masters"), admin, null, 200).get("lines")) if (l.get("id").asLong() == rm1) unit = l.get("unitId").asLong();
        String day = com.pafpl.qc.config.AppTime.today().minusDays(40).toString();
        Map<String, Object> body = riceBody(unit, day, rm1, "08:00", Map.of("brownRiceBroken", 1));
        body.put("skippedTimes", List.of("16:00"));
        JsonNode saved = call(put("/api/rice-reports"), admin, body, 200);
        assertThat(saved.get("skippedTimes").toString()).isEqualTo("[\"16:00\"]");
        Map<String, Object> bad = riceBody(unit, day, rm1, "08:00", Map.of("brownRiceBroken", 1));
        bad.put("skippedTimes", List.of("25:00"));
        call(put("/api/rice-reports"), admin, bad, 400);
        // Left out (no skippedTimes): unchanged; empty: none left out.
        Map<String, Object> keep = new HashMap<>(Map.of("unitId", unit, "reportDate", day, "shift", "DAY", "lines", List.of(), "version", saved.get("version").asLong()));
        assertThat(call(put("/api/rice-reports"), admin, keep, 200).get("skippedTimes").toString()).isEqualTo("[\"16:00\"]");
        keep.put("skippedTimes", List.of());
        assertThat(call(put("/api/rice-reports"), admin, keep, 200).get("skippedTimes").toString()).isEqualTo("[]");
        call(delete("/api/rice-reports/" + saved.get("id").asLong()), admin, null, 204);

        // The change is logged, and the dev admin can roll it back to the built-in times.
        String dev = login("devadmin", "TestDevAdmin1");
        JsonNode change = null;
        for (JsonNode e : call(get("/api/dev/activity?actor=admin&from=2020-01-01"), dev, null, 200))
            if (change == null && e.get("targetType").asText().equals("RICE_TIMES")) change = e;
        assertThat(change).isNotNull();
        assertThat(change.get("canRollBack").asBoolean()).isTrue();
        call(post("/api/dev/activity/" + change.get("id").asLong() + "/rollback"), dev, null, 200);
        assertThat(call(get("/api/masters"), qc, null, 200).get("riceTimes").toString()).isEqualTo("[\"09:00\",\"12:00\",\"15:00\",\"18:00\"]");
    }

    private static Map<String, Object> riceBody(long unit, String date, long lineId, String time, Map<String, Object> values) {
        List<Object> readings = new ArrayList<>();
        readings.add(Map.of("time", time, "values", values));
        Map<String, Object> line = new HashMap<>(Map.of("lineId", lineId, "readings", readings));
        return new HashMap<>(Map.of("unitId", unit, "reportDate", date, "shift", "DAY", "lines", List.of(line)));
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> firstLine(Map<String, Object> body) {
        return (Map<String, Object>) ((List<Object>) body.get("lines")).get(0);
    }

    private static Map<String, Object> row(String time, String batch, Map<String, Object> values) {
        // The starter accounts: "qc" is an operator, "viewer" a supervisor (both across the organization).
        return Map.of("time", time, "batchNo", batch, "dryersNo", "3", "operator", " qc  supervisor ", "qcSupervisor", "Management (view only)", "values", values);
    }

    private long unitId(String token) throws Exception {
        return call(get("/api/masters"), token, null, 200).get("units").get(0).get("id").asLong();
    }

    private long lineId(String token, String code) throws Exception {
        for (JsonNode line : call(get("/api/masters"), token, null, 200).get("lines")) {
            if (line.get("code").asText().equals(code)) return line.get("id").asLong();
        }
        throw new AssertionError("No line " + code);
    }

    /** The last token each account signed in with (an account has one session at a time). */
    private static final Map<String, String> SESSIONS = new HashMap<>();

    /** Signs in, first signing out the account's earlier session from these tests (as a person would). */
    @Test
    @Order(20)
    void wrongPasswordsNeverLockAnAccount() throws Exception {
        String admin = login("admin", "TestAdmin1");
        long unit = unitId(admin);
        JsonNode created = call(post("/api/admin/users"), admin, Map.of("username", "never.locked", "fullName", "Never Locked", "role", "VIEWER", "unitId", unit, "allLines", true), 201);
        assertThat(created.get("generatedPassword").asText()).doesNotContainPattern("[0Oo1lIi]"); // no look-alike characters
        // Username 3 to 20 characters, full name at most 50.
        call(post("/api/admin/users"), admin, Map.of("username", "a".repeat(21), "fullName", "Long Id", "role", "VIEWER", "unitId", unit, "allLines", true), 400);
        call(post("/api/admin/users"), admin, Map.of("username", "name.ok", "fullName", "A".repeat(51), "role", "VIEWER", "unitId", unit, "allLines", true), 400);
        call(post("/api/admin/users"), admin, Map.of("username", "a".repeat(20), "fullName", "A".repeat(50), "role", "VIEWER", "unitId", unit, "allLines", true), 201);

        // Any number of wrong passwords: each is refused, and the right one still works straight after.
        for (int i = 0; i < 10; i++) call(post("/api/auth/login"), null, Map.of("username", "never.locked", "password", "Wrong-guess" + i), 401);
        firstLogin("never.locked", created.get("generatedPassword").asText());

        // A reset password works at once too.
        long id = created.get("user").get("id").asLong();
        String fresh = call(post("/api/admin/users/" + id + "/reset-password"), admin, null, 200).get("generatedPassword").asText();
        firstLogin("never.locked", fresh);
    }

    @Test
    @Order(21)
    void actuatorShowsHealthAndTheVersionFromThePomAndNothingElse() throws Exception {
        // Open without signing in (probes, monitoring).
        assertThat(call(get("/actuator/health"), null, null, 200).get("status").asText()).isEqualTo("UP");
        assertThat(call(get("/actuator/health/liveness"), null, null, 200).get("status").asText()).isEqualTo("UP");
        assertThat(call(get("/actuator/health/readiness"), null, null, 200).get("status").asText()).isEqualTo("UP");
        assertThat(call(get("/actuator/health"), null, null, 200).has("components")).isFalse(); // no details

        // The version comes from pom.xml, filled in at build time (twice: info.app and the build info).
        JsonNode info = call(get("/actuator/info"), null, null, 200);
        String version = info.get("app").get("version").asText();
        assertThat(version).matches("\\d+\\.\\d+\\.\\d+.*");
        assertThat(info.get("build").get("version").asText()).isEqualTo(version);
        assertThat(info.get("build").get("artifact").asText()).isEqualTo("qc-backend");

        // GET /actuator/version: the backend version (pom.xml) and how it was built (unknown outside Jenkins).
        JsonNode v = call(get("/actuator/version"), null, null, 200);
        assertThat(v.get("application").asText()).isEqualTo("qc-backend");
        assertThat(v.get("version").asText()).isEqualTo(version);
        assertThat(v.get("build").asText()).isEqualTo("unknown");
        assertThat(v.has("commit") && v.has("image") && v.has("builtAt") && v.has("java")).isTrue();

        // Errors are counted (qc_errors_total) by status, exception and route; a refused request is one.
        String token = login("devadmin", "TestDevAdmin1");
        call(get("/api/rice-reports/999999"), token, null, 404);
        call(get("/api/auth/me"), null, null, 401);
        JsonNode names = call(get("/actuator/metrics"), null, null, 200).get("names");
        assertThat(names.toString()).contains("\"qc.errors\"", "\"jvm.memory.used\"", "\"system.cpu.usage\"");
        JsonNode notFound = call(get("/actuator/metrics/qc.errors?tag=status:404&tag=exception:ResourceNotFoundException"), null, null, 200);
        assertThat(notFound.get("measurements").get(0).get("value").asDouble()).isGreaterThanOrEqualTo(1);

        // Every answer carries a trace id, a UUID (also on each log line); nginx's is kept, anything else replaced.
        String uuid = "[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}";
        assertThat(mvc.perform(get("/actuator/health")).andReturn().getResponse().getHeader("X-Trace-Id")).matches(uuid);
        assertThat(mvc.perform(get("/actuator/health").header("X-Trace-Id", "0d6c2a4e-9b1f-4c3d-8e7a-5f2b1c0d9e8a"))
                .andReturn().getResponse().getHeader("X-Trace-Id")).isEqualTo("0d6c2a4e-9b1f-4c3d-8e7a-5f2b1c0d9e8a");
        assertThat(mvc.perform(get("/actuator/health").header("X-Trace-Id", "not-a-uuid\nfake log line"))
                .andReturn().getResponse().getHeader("X-Trace-Id")).matches(uuid);

        // Prometheus metrics, open without signing in: incoming requests, JVM, process, database pool, Tomcat.
        String metrics = mvc.perform(get("/actuator/prometheus")).andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith("text/plain")).andReturn().getResponse().getContentAsString();
        assertThat(metrics).contains(
                "http_server_requests_seconds_count{", "http_server_requests_seconds_bucket{", "uri=\"/actuator/info\"",
                "jvm_memory_used_bytes{", "jvm_gc_", "jvm_threads_live_threads{", "jvm_classes_loaded_classes{",
                "process_cpu_usage{", "process_uptime_seconds{", "hikaricp_connections_active{",
                "application=\"qc-backend\"", "system_cpu_usage{", "disk_free_bytes{", "logback_events_total{",
                "qc_errors_total{", "exception=\"NotSignedIn\"", "status=\"401\"");

        // Nothing else of the actuator is exposed, signed in or not.
        call(get("/actuator/env"), null, null, 401);
        call(get("/actuator/env"), login("devadmin", "TestDevAdmin1"), null, 404);
        call(get("/actuator"), null, null, 401);
    }

    private String login(String username, String password) throws Exception {
        String previous = SESSIONS.remove(username);
        if (previous != null) mvc.perform(post("/api/auth/logout").header("Authorization", "Bearer " + previous));
        String token = call(post("/api/auth/login"), null, Map.of("username", username, "password", password), 200).get("token").asText();
        SESSIONS.put(username, token);
        return token;
    }

    /** First sign-in with a generated password: nothing but choosing a new one is allowed until it is changed. */
    private String firstLogin(String username, String generated) throws Exception {
        String token = login(username, generated);
        call(get("/api/masters"), token, null, 403);
        String fresh = call(post("/api/auth/change-password"), token, Map.of("currentPassword", generated, "newPassword", "Chosen2026x"), 200).get("token").asText();
        SESSIONS.put(username, fresh);
        return fresh;
    }

    private JsonNode callOrg(MockHttpServletRequestBuilder req, String token, long orgId, Object body, int expected) throws Exception {
        return call(req.header("X-Org-Id", String.valueOf(orgId)), token, body, expected);
    }

    private JsonNode call(MockHttpServletRequestBuilder req, String token, Object body, int expected) throws Exception {
        if (token != null) req.header("Authorization", "Bearer " + token);
        if (body != null) req.contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(body));
        String response = mvc.perform(req).andExpect(status().is(expected)).andReturn().getResponse().getContentAsString();
        return response.isEmpty() ? null : json.readTree(response);
    }
}
