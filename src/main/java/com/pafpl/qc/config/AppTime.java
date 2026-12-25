package com.pafpl.qc.config;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Locale;

/**
 * The business calendar. Mills operate in one time zone (default Asia/Kolkata, set app.timezone to change), so
 * "today" for date validation comes from that zone, not from the server's clock (Railway/AWS run in UTC).
 */
@Component
public class AppTime {

    private static volatile Clock clock = Clock.system(ZoneId.of("Asia/Kolkata"));

    public AppTime(@Value("${app.timezone:Asia/Kolkata}") String zone) {
        clock = Clock.system(ZoneId.of(zone));
    }

    public static LocalDate today() { return LocalDate.now(clock); }

    private static final DateTimeFormatter TIME_12H = DateTimeFormatter.ofPattern("h:mm a", Locale.ENGLISH);

    /** A time as people read it in messages, Excel and the screens: "6:19 PM" (12-hour; stored times stay 24-hour). */
    public static String time12(LocalTime t) { return t == null ? "" : t.format(TIME_12H); }

    /** Tests only. */
    public static void useClock(Clock c) { clock = c; }
}
