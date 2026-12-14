package com.example.my_drive.model;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class Stamp {

    public static final int PREFIX_LENGTH = 23;

    private static final DateTimeFormatter COMPACT = DateTimeFormatter.ofPattern("uuuuMMddHHmmssSSSSSS");
    private static final DateTimeFormatter IN_FILE_NAME = DateTimeFormatter.ofPattern("uuuuMMdd_HHmmss_SSSSSS");
    private static final Pattern COMPACT_TEXT = Pattern.compile("\\d{20}");
    private static final Pattern PREFIXED = Pattern.compile("^\\d{8}_\\d{6}_\\d{6}_(.+)$", Pattern.DOTALL);

    private static LocalDateTime last = LocalDateTime.MIN;

    private Stamp() { }

    
    public static synchronized LocalDateTime next() {
        LocalDateTime now = LocalDateTime.now().truncatedTo(ChronoUnit.MICROS);
        if (!now.isAfter(last)) now = last.plus(1, ChronoUnit.MICROS);
        last = now;
        return now;
    }

    public static String text(LocalDateTime stamp) {
        return COMPACT.format(stamp);
    }

    public static LocalDateTime parse(String text) {
        if (text == null || !COMPACT_TEXT.matcher(text).matches()) return null;
        try {
            return LocalDateTime.parse(text, COMPACT);
        } catch (RuntimeException e) {
            return null;
        }
    }

    public static String prefix(LocalDateTime stamp) {
        return IN_FILE_NAME.format(stamp) + "_";
    }

    public static String displayName(String storedName) {
        if (storedName == null) return "";
        Matcher m = PREFIXED.matcher(storedName);
        return m.matches() ? m.group(1) : storedName;
    }
}