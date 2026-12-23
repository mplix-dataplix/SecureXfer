package com.example.my_drive.service;

import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** Geometry for the per-day charts, so the page can draw bars or a curve as plain SVG. */
public final class TrendBars {

    private static final int LEFT = 44, RIGHT = 550, TOP = 14, BASE = 190;

    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("d MMM", Locale.ENGLISH);
    private static final DateTimeFormatter WEEKDAY = DateTimeFormatter.ofPattern("EEE", Locale.ENGLISH);

    public record Point(String tip, String label, int x, int cx, int y, int height) { }
    public record Tick(int y, String label) { }
    public record Chart(List<Point> points, List<Tick> ticks, int barWidth, int trackHeight,
                        String line, String area, String summary) { }

    private TrendBars() { }

    /** The last "days" days, oldest first. "unit" divides the raw values (1 for counts, 1048576 for MB). */
    public static Chart build(LocalDate today, int days, Map<LocalDate, Long> perDay, long unit, String suffix) {
        double max = 0, total = 0;
        for (int i = 0; i < days; i++) {
            double v = perDay.getOrDefault(today.minusDays(i), 0L) / (double) unit;
            max = Math.max(max, v);
            total += v;
        }
        long step = niceStep(max / 4);
        double top = step * 4.0;
        double slot = (RIGHT - LEFT) / (double) days;
        int barWidth = (int) Math.max(4, Math.min(16, slot * 0.6));

        List<Point> points = new ArrayList<>();
        StringBuilder line = new StringBuilder();
        int lastX = 0, lastY = 0;
        for (int i = 0; i < days; i++) {
            LocalDate date = today.minusDays(days - 1L - i);
            double v = perDay.getOrDefault(date, 0L) / (double) unit;
            int cx = (int) Math.round(LEFT + slot * i + slot / 2);
            int y = (int) Math.round(BASE - v / top * (BASE - TOP));
            String label = days <= 7 ? date.format(WEEKDAY) : (days - 1 - i) % 5 == 0 ? date.format(DAY) : "";
            points.add(new Point(date.format(DAY) + ": " + text(v) + suffix, label,
                    cx - barWidth / 2, cx, y, BASE - y));
            if (i == 0) {
                line.append("M").append(cx).append(' ').append(y);
            } else {                                   // level at each day, so the curve never dips below zero
                int mid = (lastX + cx) / 2;
                line.append(" C").append(mid).append(' ').append(lastY).append(' ')
                        .append(mid).append(' ').append(y).append(' ').append(cx).append(' ').append(y);
            }
            lastX = cx;
            lastY = y;
        }
        String area = line + " L" + lastX + " " + BASE + " L" + points.get(0).cx() + " " + BASE + " Z";
        List<Tick> ticks = new ArrayList<>();
        for (int i = 0; i <= 4; i++) {
            ticks.add(new Tick(BASE - i * (BASE - TOP) / 4, String.valueOf(step * i)));
        }
        return new Chart(points, ticks, barWidth, BASE - TOP, line.toString(), area,
                text(total) + suffix + " in the last " + days + " days");
    }

    /** 1, 2, 5, 10, 20, 50 ... the first that is at least "raw". */
    private static long niceStep(double raw) {
        for (long power = 1; ; power *= 10) {
            for (long m : new long[] {1, 2, 5}) {
                if (m * power >= raw) return m * power;
            }
        }
    }

    private static String text(double v) {
        return v == Math.rint(v) ? String.format(Locale.ENGLISH, "%,d", (long) v)
                : String.format(Locale.ENGLISH, "%,.1f", v);
    }
}