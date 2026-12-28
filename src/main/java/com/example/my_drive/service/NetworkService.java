package com.example.my_drive.service;

import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.util.*;
import java.util.concurrent.*;
import java.util.regex.Pattern;

/** IPv4 settings through NetworkManager. Every change is undone unless it is confirmed in time. */
@Service
public class NetworkService {

    public static final int ROLLBACK_SECONDS = 60;
    private static final Logger log = LoggerFactory.getLogger(NetworkService.class);
    private static final Pattern IPV4 = Pattern.compile("((25[0-5]|2[0-4]\\d|1\\d\\d|[1-9]?\\d)(\\.|$)){4}(?<!\\.)");
    private static final String[] KEYS = {"ipv4.method", "ipv4.addresses", "ipv4.gateway", "ipv4.dns", "ipv4.routes"};

    public record Settings(String device, String connection, String address, String prefix, String gateway, String dns) { }
    public record Route(String destination, String gateway, String device) { }
    public record Change(List<String> summary, Map<String, String> values, String newAddress) implements java.io.Serializable { }

    private final List<String> privileged;
    private final ScheduledExecutorService timer = Executors.newSingleThreadScheduledExecutor();
    private ScheduledFuture<?> rollback;

    public NetworkService(@Value("${app.network.nmcli:sudo -n /usr/bin/nmcli}") String command) {
        this.privileged = List.of(command.trim().split("\\s+"));
    }

    public Settings current() {
        String device = routes().stream().filter(r -> r.destination().equals("default")).map(Route::device).findFirst()
                .orElseThrow(() -> new IllegalStateException("No active network connection was found."));
        String connection = read("GENERAL.CONNECTION", "device", "show", device);
        String[] address = first(read("IP4.ADDRESS", "device", "show", device)).split("/");
        return new Settings(device, connection, address[0], address.length > 1 ? address[1] : "",
                read("IP4.GATEWAY", "device", "show", device),
                read("IP4.DNS", "device", "show", device).replace(" | ", ", "));
    }

    public List<Route> routes() {
        List<Route> result = new ArrayList<>();
        for (String line : run(List.of("ip", "-4", "route", "show")).split("\n")) {
            String[] p = line.trim().split("\\s+");
            if (p[0].isEmpty()) continue;
            result.add(new Route(p[0], after(p, "via"), after(p, "dev")));
        }
        return result;
    }

    /** Routes saved on the connection, each as "network/prefix gateway". Only these can be removed. */
    public List<String> savedRoutes(String connection) {
        String value = read("ipv4.routes", "connection", "show", connection);
        return value.isBlank() ? List.of() : List.of(value.split(",\\s*"));
    }

    public Change settingsChange(String address, String mask, String gateway, String dns) {
        int prefix = prefix(mask);
        long ip = ip(address, "IP address"), gw = ip(gateway, "Gateway"), bits = bits(prefix);
        if (prefix > 30) throw new IllegalArgumentException("Use a prefix from 1 to 30.");
        long first = ip >>> 24, host = ip & ~bits & 0xFFFFFFFFL, size = ~bits & 0xFFFFFFFFL;
        if (first == 0 || first == 127 || first >= 224 || host == 0 || host == size)
            throw new IllegalArgumentException("That IP address cannot be used by a computer on this subnet.");
        if ((gw & bits) != (ip & bits) || gw == ip)
            throw new IllegalArgumentException("The gateway must be another address in the same subnet.");
        List<String> servers = new ArrayList<>();
        for (String server : dns.split("[,\\s]+")) {
            if (server.isEmpty()) continue;
            ip(server, "DNS server");
            servers.add(server);
        }
        Map<String, String> values = new LinkedHashMap<>();
        values.put("ipv4.method", "manual");
        values.put("ipv4.addresses", address.trim() + "/" + prefix);
        values.put("ipv4.gateway", gateway.trim());
        values.put("ipv4.dns", String.join(",", servers));
        return new Change(List.of("IP address: " + address.trim() + "/" + prefix, "Gateway: " + gateway.trim(),
                "DNS: " + (servers.isEmpty() ? "none" : String.join(", ", servers))), values, address.trim());
    }

    public Change addRoute(String address, String mask, String gateway) {
        int prefix = prefix(mask);
        long network = ip(address, "Route address");
        ip(gateway, "Route gateway");
        if ((network & ~bits(prefix) & 0xFFFFFFFFL) != 0)
            throw new IllegalArgumentException("The route address does not match its netmask (host bits must be 0).");
        String route = address.trim() + "/" + prefix + " " + gateway.trim();
        List<String> all = new ArrayList<>(savedRoutes(current().connection()));
        all.add(route);
        return new Change(List.of("Add route " + route), Map.of("ipv4.routes", String.join(", ", all)), null);
    }

    public Change removeRoute(String route) {
        List<String> all = new ArrayList<>(savedRoutes(current().connection()));
        if (!all.remove(route)) throw new IllegalArgumentException("That route no longer exists.");
        return new Change(List.of("Remove route " + route), Map.of("ipv4.routes", String.join(", ", all)), null);
    }

    public synchronized boolean pending() {
        return rollback != null && !rollback.isDone();
    }

    public synchronized void apply(Change change) {
        if (pending()) throw new IllegalStateException("Keep or undo the previous change first.");
        privileged("--version");                       // fail now if the app has no permission
        String connection = current().connection();
        Map<String, String> before = new LinkedHashMap<>();
        for (String key : KEYS) before.put(key, read(key, "connection", "show", connection));
        // A short delay lets the reply reach the browser before the address moves.
        timer.schedule(() -> write(connection, change.values()), 2, TimeUnit.SECONDS);
        rollback = timer.schedule(() -> write(connection, before), ROLLBACK_SECONDS, TimeUnit.SECONDS);
        undo = () -> write(connection, before);
    }

    private Runnable undo;

    public synchronized void keep() {
        if (!pending()) throw new IllegalStateException("Too late: the old settings were already restored.");
        rollback.cancel(false);
    }

    public synchronized void revert() {
        if (pending() && rollback.cancel(false)) timer.execute(undo);
    }

    /** Stopping the app must not leave an unconfirmed change behind. */
    @PreDestroy
    void shutdown() {
        if (pending()) undo.run();
        timer.shutdownNow();
    }

    private void write(String connection, Map<String, String> values) {
        try {
            List<String> args = new ArrayList<>(List.of("connection", "modify", connection));
            values.forEach((key, value) -> { args.add(key); args.add(value); });
            privileged(args.toArray(String[]::new));
            privileged("connection", "up", connection);
        } catch (RuntimeException e) {
            log.error("Network settings could not be applied", e);
        }
    }

    private void privileged(String... args) {
        List<String> command = new ArrayList<>(privileged);
        command.addAll(List.of(args));
        run(command);
    }

    private static String read(String field, String... args) {
        List<String> command = new ArrayList<>(List.of("nmcli", "-g", field));
        command.addAll(List.of(args));
        return run(command).trim().replace("\\:", ":");
    }

    /** Arguments are passed one by one, never through a shell. */
    private static String run(List<String> command) {
        try {
            Process process = new ProcessBuilder(command).redirectErrorStream(true).start();
            String output = new String(process.getInputStream().readAllBytes());
            if (!process.waitFor(30, TimeUnit.SECONDS) || process.exitValue() != 0)
                throw new IllegalStateException("Network command failed: " + output.trim());
            return output;
        } catch (IOException e) {
            throw new IllegalStateException("Network command could not run.", e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Interrupted.", e);
        }
    }

    private static long ip(String text, String name) {
        String value = text == null ? "" : text.trim();
        if (!IPV4.matcher(value).matches()) throw new IllegalArgumentException(name + " is not a valid IPv4 address.");
        long n = 0;
        for (String part : value.split("\\.")) n = n << 8 | Integer.parseInt(part);
        return n;
    }

    private static long bits(int prefix) {
        return 0xFFFFFFFFL << (32 - prefix) & 0xFFFFFFFFL;
    }

    /** Accepts "24" or "255.255.255.0". */
    private static int prefix(String mask) {
        String value = mask == null ? "" : mask.trim();
        if (value.matches("[1-9]|[12]\\d|3[0-2]")) return Integer.parseInt(value);
        long m = ip(value, "Netmask");
        for (int p = 1; p <= 32; p++) if (bits(p) == m) return p;
        throw new IllegalArgumentException("Netmask is not valid.");
    }

    private static String first(String value) {
        return value.split(" \\| ")[0];
    }

    private static String after(String[] parts, String word) {
        for (int i = 0; i < parts.length - 1; i++) if (parts[i].equals(word)) return parts[i + 1];
        return "";
    }
}