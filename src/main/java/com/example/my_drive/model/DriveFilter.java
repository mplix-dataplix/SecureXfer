package com.example.my_drive.model;

import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Locale;

/** The filters of the My Drive page. They apply to the folder being viewed. */
public record DriveFilter(String q, String type, String within, LocalDate from, LocalDate to) {

    public boolean isActive() {
        return !q.isBlank() || !type.isEmpty() || !within.isEmpty() || from != null || to != null;
    }

    public List<DriveItem> apply(List<DriveItem> items) {
        String name = q.trim().toLowerCase(Locale.ROOT);
        LocalDate first = from != null && to != null && from.isAfter(to) ? to : from;   // typed backwards
        LocalDate last = first == from ? to : from;
        LocalDateTime start = first == null ? null : first.atStartOfDay();
        LocalDateTime end = last == null ? null : last.plusDays(1).atStartOfDay();      // end date is inclusive
        Duration window = switch (within) {
            case "1h"  -> Duration.ofHours(1);
            case "6h"  -> Duration.ofHours(6);
            case "1d"  -> Duration.ofDays(1);
            case "7d"  -> Duration.ofDays(7);
            case "30d" -> Duration.ofDays(30);
            default    -> null;
        };
        LocalDateTime since = window == null ? null : LocalDateTime.now().minus(window);

        return items.stream()
                .filter(i -> name.isEmpty() || i.getName().toLowerCase(Locale.ROOT).contains(name))
                .filter(i -> !type.equals("files") || !i.isFolder())
                .filter(i -> !type.equals("folders") || i.isFolder())
                .filter(i -> notBefore(i.getUploadTime(), start) && notBefore(i.getUploadTime(), since))
                .filter(i -> end == null || (i.getUploadTime() != null && i.getUploadTime().isBefore(end)))
                .toList();
    }

    /** An empty folder has no upload time, so any date filter leaves it out. */
    private static boolean notBefore(LocalDateTime time, LocalDateTime limit) {
        return limit == null || (time != null && !time.isBefore(limit));
    }
}