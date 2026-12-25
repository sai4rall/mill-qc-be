package com.pafpl.qc.service;

import com.pafpl.qc.domain.Enums.Shift;

import java.util.Arrays;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Rice reading times. Kept as 24-hour "HH:mm" and stored as "09:00,12:00,…". A night shift runs past midnight, so its
 * times sort 21:00, 00:00, 03:00 … (morning hours after the evening ones).
 */
public final class RiceTimes {
    private RiceTimes() {}

    public static final List<String> DAY_DEFAULT = List.of("09:00", "12:00", "15:00", "18:00");
    public static final List<String> NIGHT_DEFAULT = List.of("21:00", "00:00", "03:00", "06:00");
    /** At most this many standard times per shift. */
    public static final int MAX = 12;
    private static final Pattern TIME = Pattern.compile("^([01]\\d|2[0-3]):[0-5]\\d$");

    /** A stored list ("09:00,12:00") as times; null or blank gives {@code fallback}. */
    public static List<String> parse(String stored, List<String> fallback) {
        if (stored == null || stored.isBlank()) return fallback;
        return Arrays.stream(stored.split(",")).map(String::trim).filter(t -> !t.isEmpty()).toList();
    }

    /** Times to store: null for none. */
    public static String join(List<String> times) {
        return times == null || times.isEmpty() ? null : String.join(",", times);
    }

    /** Minutes in shift order: in a night shift the hours before noon come after the evening ones. */
    public static int order(String time, Shift shift) {
        int minutes = Integer.parseInt(time.substring(0, 2)) * 60 + Integer.parseInt(time.substring(3));
        return shift == Shift.NIGHT && minutes < 12 * 60 ? minutes + 24 * 60 : minutes;
    }

    /**
     * Checks and tidies a list of times: each HH:mm (00:00 – 23:59), no repeats, at most {@code max}; sorted in shift order.
     * {@code what} names the list in messages.
     */
    public static List<String> checked(List<String> times, Shift shift, int min, int max, String what) {
        if (times == null) throw new IllegalArgumentException(what + ": the times are missing");
        Set<String> seen = new LinkedHashSet<>();
        for (String t : times) {
            if (t == null || !TIME.matcher(t).matches()) throw new IllegalArgumentException(what + ": \"" + t + "\" is not a time (HH:mm, 00:00 to 23:59)");
            if (!seen.add(t)) throw new IllegalArgumentException(what + ": " + t + " is listed twice");
        }
        if (seen.size() < min) throw new IllegalArgumentException(what + ": at least " + min + " time" + (min == 1 ? "" : "s") + " needed");
        if (seen.size() > max) throw new IllegalArgumentException(what + ": at most " + max + " times");
        return seen.stream().sorted(Comparator.comparingInt(t -> order(t, shift))).toList();
    }
}
