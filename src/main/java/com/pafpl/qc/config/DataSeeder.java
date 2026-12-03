package com.pafpl.qc.config;

import com.pafpl.qc.domain.DryerParam;
import com.pafpl.qc.domain.Enums.ReportStatus;
import com.pafpl.qc.domain.Enums.Role;
import com.pafpl.qc.domain.RiceParam;
import com.pafpl.qc.entity.*;
import com.pafpl.qc.repository.DryerReportRepository;
import com.pafpl.qc.repository.RiceReportRepository;
import com.pafpl.qc.repository.UserRepository;
import com.pafpl.qc.service.DryerReportService;
import com.pafpl.qc.service.RiceReportService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Random;

/**
 * First-start set-up: the three starter accounts, the out-of-limit counts of reports loaded by SQL, and (only when
 * {@code app.seed.demo-history} is on) made-up reports for the days before the sample day so the dashboard has a trend to show.
 */
@Component
public class DataSeeder implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(DataSeeder.class);
    static final LocalDate SAMPLE_DAY = LocalDate.of(2026, 11, 11);

    private final UserRepository users;
    private final PasswordEncoder passwordEncoder;
    private final RiceReportRepository riceReports;
    private final DryerReportRepository dryerReports;
    private final RiceReportService riceService;
    private final DryerReportService dryerService;
    private final com.pafpl.qc.repository.OrganizationRepository orgs;

    /** The organization created by the V4 migration; everything recorded before organizations existed is its. */
    private static final long FIRST_ORG = 1L;

    // No passwords in the code: when a starter password is not configured, a random one is generated and shown once in the log.
    @Value("${app.seed.dev-admin-password:}") private String devAdminPassword;
    /** Starter accounts must choose their own password at the first sign-in (off only for automated tests). */
    @Value("${app.seed.require-password-change:true}") private boolean requirePasswordChange;
    @Value("${app.seed.admin-password:}") private String adminPassword;
    @Value("${app.seed.qc-password:}") private String qcPassword;
    @Value("${app.seed.viewer-password:}") private String viewerPassword;
    private final com.pafpl.qc.service.PasswordGeneratorService passwordGenerator;
    @Value("${app.seed.demo-history:false}") private boolean demoHistory;
    @Value("${app.seed.demo-history-days:10}") private int demoHistoryDays;

    public DataSeeder(UserRepository users, PasswordEncoder passwordEncoder, RiceReportRepository riceReports,
                      DryerReportRepository dryerReports, RiceReportService riceService, DryerReportService dryerService,
                      com.pafpl.qc.repository.OrganizationRepository orgs, com.pafpl.qc.service.PasswordGeneratorService passwordGenerator) {
        this.passwordGenerator = passwordGenerator;
        this.orgs = orgs;
        this.users = users;
        this.passwordEncoder = passwordEncoder;
        this.riceReports = riceReports;
        this.dryerReports = dryerReports;
        this.riceService = riceService;
        this.dryerService = dryerService;
    }

    @Override
    @Transactional
    public void run(ApplicationArguments args) {
        if (!users.existsByRole(Role.DEV_ADMIN)) {
            User dev = user("devadmin", "Developer (all organizations)", Role.DEV_ADMIN, devAdminPassword);
            dev.setOrgId(null);
            users.save(dev);
            log.warn("Created the dev admin account devadmin. It must choose a new password at the first sign-in.");
        }
        if (users.findByOrgIdOrderByUsernameAsc(FIRST_ORG).isEmpty()) {
            user("admin", "Administrator", Role.ADMIN, adminPassword);
            user("qc", "QC Supervisor", Role.QC_SUPERVISOR, qcPassword);
            user("viewer", "Management (view only)", Role.VIEWER, viewerPassword);
            log.warn("Created starter accounts admin / qc / viewer. Change their passwords before real use.");
        }
        if (demoHistory) seedDemoHistory();
        orgs.findAll().forEach(o -> {
            riceService.recountOrg(o.getId());
            dryerService.recountOrg(o.getId());
        });
    }

    private User user(String username, String fullName, Role role, String configured) {
        String password = configured;
        if (password == null || password.isBlank()) {
            password = passwordGenerator.generate();
            // Shown once so the first person can sign in; the account must choose its own password at the first sign-in.
            log.warn("Starter account {} has no configured password; generated one (shown only now): {}", username, password);
        }
        User u = new User();
        u.setOrgId(FIRST_ORG);
        u.setUsername(username);
        u.setFullName(fullName);
        u.setRole(role);
        u.setPassword(passwordEncoder.encode(password));
        u.setMustChangePassword(requirePasswordChange);
        u.setCreatedAt(LocalDateTime.now());
        return users.save(u);
    }

    /**
     * Copies the sample day's two reports onto each of the previous days with small random variation (fixed seed, so
     * every installation gets the same figures). These are illustrative, not real plant data; they are marked
     * created by "demo".
     */
    private void seedDemoHistory() {
        RiceReport rice = riceReports.findAll().stream().filter(r -> r.getReportDate().equals(SAMPLE_DAY)).findFirst().orElse(null);
        DryerReport dryer = dryerReports.findAll().stream().filter(r -> r.getReportDate().equals(SAMPLE_DAY)).findFirst().orElse(null);
        if (rice == null || dryer == null) return;
        Random random = new Random(20261111L);
        int created = 0;
        for (int back = 1; back <= demoHistoryDays; back++) {
            LocalDate day = SAMPLE_DAY.minusDays(back);
            // A slow drift plus noise, so the charts show a trend rather than a flat line.
            double drift = 1 + 0.012 * back;
            if (riceReports.findByUnitIdAndReportDateAndShift(rice.getUnitId(), day, rice.getShift()).isEmpty()) {
                riceReports.save(copy(rice, day, random, drift));
                created++;
            }
            if (dryerReports.findByUnitIdAndReportDate(dryer.getUnitId(), day).isEmpty()) {
                dryerReports.save(copy(dryer, day, random, drift));
                created++;
            }
        }
        if (created > 0) log.info("Created {} illustrative demo reports for the {} days before {}", created, demoHistoryDays, SAMPLE_DAY);
    }

    private static RiceReport copy(RiceReport source, LocalDate day, Random random, double drift) {
        RiceReport r = new RiceReport();
        r.setUnitId(source.getUnitId());
        r.setReportDate(day);
        r.setShift(source.getShift());
        stamp(day.atTime(18, 30), r::setStatus, r::setCreatedBy, r::setCreatedAt, r::setUpdatedBy, r::setUpdatedAt, r::setSubmittedBy, r::setSubmittedAt);
        for (RiceReportLine sl : source.getLines()) {
            RiceReportLine l = new RiceReportLine();
            l.setReport(r);
            l.setLineId(sl.getLineId());
            l.setVarietyLabel(sl.getVarietyLabel());
            l.setYielding(vary(sl.getYielding(), random, 0.015, 2 - drift)); // yield a little lower further back
            for (RiceReading sx : sl.getReadings()) {
                RiceReading x = new RiceReading();
                x.setReportLine(l);
                x.setReadingTime(sx.getReadingTime());
                for (RiceParam p : RiceParam.values()) {
                    boolean moisture = p == RiceParam.MC || p == RiceParam.KETT;
                    p.write(x, vary(p.read(sx), random, moisture ? 0.01 : 0.07, moisture ? 1 : drift));
                }
                l.getReadings().add(x);
            }
            r.getLines().add(l);
        }
        return r;
    }

    private static DryerReport copy(DryerReport source, LocalDate day, Random random, double drift) {
        DryerReport r = new DryerReport();
        r.setUnitId(source.getUnitId());
        r.setReportDate(day);
        stamp(day.plusDays(1).atTime(8, 45), r::setStatus, r::setCreatedBy, r::setCreatedAt, r::setUpdatedBy, r::setUpdatedAt, r::setSubmittedBy, r::setSubmittedAt);
        for (DryerReading sx : source.getReadings()) {
            DryerReading x = new DryerReading();
            x.setReport(r);
            x.setLineId(sx.getLineId());
            x.setSerialNo(sx.getSerialNo());
            x.setReadingTime(sx.getReadingTime());
            x.setVariety(sx.getVariety());
            x.setBatchNo(sx.getBatchNo());
            x.setDryersNo(sx.getDryersNo());
            x.setSiloNo(sx.getSiloNo());
            x.setOperatorName(sx.getOperatorName());
            x.setQcSupervisor(sx.getQcSupervisor());
            for (DryerParam p : DryerParam.values()) {
                boolean steady = p == DryerParam.MC || p == DryerParam.BATCH_HOURS;
                p.write(x, steady ? vary(p.read(sx), random, p == DryerParam.MC ? 0.008 : 0, 1) : vary(p.read(sx), random, 0.08, drift));
            }
            r.getReadings().add(x);
        }
        return r;
    }

    private interface Setter<T> { void set(T value); }

    private static void stamp(LocalDateTime at, Setter<ReportStatus> status, Setter<String> createdBy, Setter<LocalDateTime> createdAt,
                              Setter<String> updatedBy, Setter<LocalDateTime> updatedAt, Setter<String> submittedBy, Setter<LocalDateTime> submittedAt) {
        status.set(ReportStatus.SUBMITTED);
        createdBy.set("demo"); createdAt.set(at);
        updatedBy.set("demo"); updatedAt.set(at);
        submittedBy.set("demo"); submittedAt.set(at);
    }

    /** value × factor × (1 ± spread), rounded to one decimal like the plant's readings; blanks and zeros stay as they are. */
    private static BigDecimal vary(BigDecimal value, Random random, double spread, double factor) {
        if (value == null || value.signum() == 0) return value;
        double v = value.doubleValue() * factor * (1 + (random.nextDouble() * 2 - 1) * spread);
        return BigDecimal.valueOf(v).setScale(1, RoundingMode.HALF_UP).setScale(2);
    }
}
