package com.example.my_drive.service;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.*;
import java.util.concurrent.TimeUnit;

/** NTP servers, timezone and clock, through chrony and timedatectl. */
@Service
public class NtpService {

    public record Status(long epoch, String zone, boolean automatic, boolean running, boolean synced,
                         String primary, String secondary) { }

    private static final String NAME = "[A-Za-z0-9]([A-Za-z0-9.-]{0,251}[A-Za-z0-9])?";

    private final List<String> helper;

    public NtpService(@Value("${app.ntp.helper:sudo -n /usr/local/sbin/mydrive-ntp}") String command) {
        this.helper = List.of(command.trim().split("\\s+"));
    }

    public Status status() {
        Map<String, String> shown = new HashMap<>();
        for (String line : run(List.of("timedatectl", "show")).split("\n")) {
            String[] p = line.split("=", 2);
            if (p.length == 2) shown.put(p[0], p[1].trim());
        }
        List<String> servers = new ArrayList<>();
        try {
            for (String line : Files.readAllLines(Path.of("/etc/chrony.conf"))) {
                String[] p = line.trim().split("\\s+");
                if (p.length > 1 && (p[0].equals("server") || p[0].equals("pool"))) servers.add(p[1]);
            }
        } catch (IOException e) {
            throw new IllegalStateException("/etc/chrony.conf could not be read.", e);
        }
        // is-active exits with an error when stopped, so its status is not checked
        boolean running = output(List.of("systemctl", "is-active", "chronyd")).trim().equals("active");
        return new Status(System.currentTimeMillis(), shown.get("Timezone"), "yes".equals(shown.get("NTP")),
                running, "yes".equals(shown.get("NTPSynchronized")),
                servers.isEmpty() ? "" : servers.get(0), servers.size() < 2 ? "" : servers.get(1));
    }

    public List<String> zones() {
        return List.of(run(List.of("timedatectl", "list-timezones")).trim().split("\n"));
    }

    /** Everything is checked before anything changes. A blank time leaves the clock alone. */
    public synchronized void save(String primary, String secondary, String zone, String time) {
        String first = primary.trim(), second = secondary.trim();
        if (!first.matches(NAME) || !second.matches(NAME))
            throw new IllegalArgumentException("Enter two NTP servers, each a host name or IPv4 address.");
        if (first.equalsIgnoreCase(second))
            throw new IllegalArgumentException("The two NTP servers must be different.");
        if (!zones().contains(zone)) throw new IllegalArgumentException("Unknown timezone.");
        String manual = null;
        if (!time.isBlank()) {
            try {
                LocalDateTime t = LocalDateTime.parse(time);
                if (t.getYear() < 2000 || t.getYear() > 2099) throw new IllegalArgumentException("Year must be 2000 to 2099.");
                manual = t.format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss"));
            } catch (DateTimeParseException e) {
                throw new IllegalArgumentException("The date and time are not valid.");
            }
        }
        helper("check");
        helper("timezone", zone);
        helper("servers", first, second);
        if (manual != null) helper("time", manual);
    }

    public synchronized void start() {
        helper("start");
    }

    public synchronized void stop() {
        helper("stop");
    }

    private void helper(String... args) {
        List<String> command = new ArrayList<>(helper);
        command.addAll(List.of(args));
        run(command);
    }

    private static String run(List<String> command) {
        return execute(command, true);
    }

    private static String output(List<String> command) {
        return execute(command, false);
    }

    private static String execute(List<String> command, boolean mustSucceed) {
        try {
            Process process = new ProcessBuilder(command).redirectErrorStream(true).start();
            String text = new String(process.getInputStream().readAllBytes());
            if (!process.waitFor(30, TimeUnit.SECONDS) || mustSucceed && process.exitValue() != 0)
                throw new IllegalStateException("Time command failed: " + text.trim());
            return text;
        } catch (IOException e) {
            throw new IllegalStateException("Time command could not run.", e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Interrupted.", e);
        }
    }
}