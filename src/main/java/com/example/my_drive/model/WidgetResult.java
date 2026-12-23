package com.example.my_drive.model;

import java.time.LocalTime;
import java.time.format.DateTimeFormatter;

/** What one dashboard card has to show: "ok" with data, "empty" or "error". */
public record WidgetResult<T>(String state, T data, String updated) {

    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("HH:mm:ss");

    public static <T> WidgetResult<T> ok(T data) {
        return of("ok", data);
    }

    public static <T> WidgetResult<T> empty() {
        return of("empty", null);
    }

    public static <T> WidgetResult<T> error() {
        return of("error", null);
    }

    private static <T> WidgetResult<T> of(String state, T data) {
        return new WidgetResult<>(state, data, LocalTime.now().format(TIME));
    }
}