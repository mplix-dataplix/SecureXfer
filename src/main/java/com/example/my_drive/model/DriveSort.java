package com.example.my_drive.model;

import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.function.Function;

/** Column sorting of the My Drive table. An empty or unknown key keeps the original order. */
public record DriveSort(String key, String dir) {

    public List<DriveItem> apply(List<DriveItem> items) {
        Comparator<DriveItem> column = switch (key) {
            case "name"     -> by(i -> lower(i.getName()));
            case "size"     -> by(DriveItem::getSizeBytes);
            case "type"     -> by(i -> lower(i.getTypeText()));
            case "uploaded" -> by(DriveItem::getUploadTime);
            case "ip"       -> by(i -> ipKey(i.getIpAddress()));
            default         -> null;
        };
        if (column == null) return items;
        // Name and type keep folders on top. Size, time and IP sort files and folders together.
        boolean grouped = key.equals("name") || key.equals("type");
        Comparator<DriveItem> foldersFirst = Comparator.comparing(i -> grouped && !i.isFolder());
        return items.stream()
                .sorted(foldersFirst.thenComparing(column).thenComparing(i -> lower(i.getName())))
                .toList();
    }

    /** Compares one value, honouring the direction. Missing values always go last. */
    private <T extends Comparable<? super T>> Comparator<DriveItem> by(Function<DriveItem, T> value) {
        Comparator<T> order = "desc".equals(dir) ? Comparator.reverseOrder() : Comparator.naturalOrder();
        return Comparator.comparing(value, Comparator.nullsLast(order));
    }

    private static String lower(String s) {
        return s == null ? "" : s.toLowerCase(Locale.ROOT);
    }

    /** Pads IPv4 parts so that 10.0.0.9 comes before 10.0.0.10. */
    private static String ipKey(String ip) {
        if (ip == null || ip.isBlank()) return null;
        if (!ip.matches("\\d{1,3}(\\.\\d{1,3}){3}")) return ip.toLowerCase(Locale.ROOT);
        String[] p = ip.split("\\.");
        return String.format("%3s.%3s.%3s.%3s", p[0], p[1], p[2], p[3]);
    }
}