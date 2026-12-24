package com.example.my_drive.service;

import com.example.my_drive.dao.DashboardWidgetDAO;
import com.example.my_drive.dao.FileDAO;
import com.example.my_drive.model.FileUpload;
import com.example.my_drive.model.ProductInfo;
import com.example.my_drive.model.Stamp;
import com.example.my_drive.model.WidgetResult;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.core.session.SessionInformation;
import org.springframework.security.core.session.SessionRegistry;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.stereotype.Service;

import java.nio.file.Path;
import java.nio.file.Paths;
import java.security.Principal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

/**
 * What each admin-dashboard card shows. A card that has nothing to show is "empty"; a card that
 * throws is turned into "error" by the controller, so one broken card never breaks the others.
 */
@Service
public class DashboardWidgetService {

    private static final int TREND_DAYS = 7;
    private static final int RECENT = 6;
    private static final int NAMES_SHOWN = 12;

    public record Meter(String label, boolean known, int percent, String detail, String level) { }
    public record HealthView(List<Meter> meters, String uptime, int cores) { }
    public record Periods<T>(T week, T month) { }
    public record UploaderRow(String name, String files, String size) { }
    public record RecentUpload(String name, String user, String when, String size, String status, String badge) { }
    public record ActiveUsers(int count, List<String> names, int more) { }

    public record VersionShare(String version, long count, double share, double start) { }

    public record Transfers(long queued, long completed) { }
    public record LockedAccounts(int count, List<String> names, int more) { }

    /** One of the four figures along the top of the admin dashboard. */
    public record Kpi(String title, String value, String note, String icon, String change, boolean down) { }

    private final DashboardWidgetDAO dao;
    private final FileDAO fileDAO;
    private final SessionRegistry sessionRegistry;
    private final Path storage;
    private final long idleMillis;

    public DashboardWidgetService(DashboardWidgetDAO dao, FileDAO fileDAO, SessionRegistry sessionRegistry,
                                  @Value("${file.storage.location:uploads}") String storage,
                                  @Value("${app.session.timeout-minutes}") long timeoutMinutes) {
        this.dao = dao;
        this.fileDAO = fileDAO;
        this.sessionRegistry = sessionRegistry;
        this.storage = Paths.get(storage);
        this.idleMillis = timeoutMinutes * 60_000L;
    }

    public WidgetResult<List<ProductInfo>> products() {
        List<ProductInfo> rows = dao.findProducts();
        return rows.isEmpty() ? WidgetResult.empty() : WidgetResult.ok(rows);
    }

    public WidgetResult<List<VersionShare>> softwareVersions() {
        var perVersion = dao.machinesPerVersion();
        long total = perVersion.values().stream().mapToLong(Long::longValue).sum();
        if (total == 0) return WidgetResult.empty();
        List<VersionShare> rows = new java.util.ArrayList<>();
        double start = 0;                                  // where this slice begins, in percent of the pie
        for (var e : perVersion.entrySet()) {
            double share = e.getValue() * 100.0 / total;
            rows.add(new VersionShare(e.getKey(), e.getValue(), share, start));
            start += share;
        }
        return WidgetResult.ok(rows);
    }

    public WidgetResult<Transfers> transfers() {
        long queued = dao.countShares("QUEUED");
        long completed = dao.countShares("SHARED");
        return queued + completed == 0 ? WidgetResult.empty() : WidgetResult.ok(new Transfers(queued, completed));
    }

    public WidgetResult<LockedAccounts> lockedAccounts() {
        List<String> names = dao.findLockedUsernames();
        if (names.isEmpty()) return WidgetResult.empty();
        List<String> shown = names.stream().limit(NAMES_SHOWN).toList();
        return WidgetResult.ok(new LockedAccounts(names.size(), shown, names.size() - shown.size()));
    }

    /** System-wide figures, drawn with the page itself (no script). */
    public List<Kpi> summary() {
        long users = dao.number("select count(*) from users");
        long newUsers = dao.number("select count(*) from users where created_at >= ?",
                java.sql.Timestamp.valueOf(since(TREND_DAYS)));
        long locked = dao.number("select count(*) from users where enabled = false");
        var uploads = dao.uploadsPerDay(since(TREND_DAYS * 2));
        var bytes = dao.bytesPerDay(since(TREND_DAYS * 2));
        long[] n = twoWeeks(uploads);
        long[] b = twoWeeks(bytes);
        long completed = dao.countShares("SHARED");
        long queued = dao.countShares("QUEUED");
        return List.of(
                kpi("Total users", count(users), count(locked) + " locked", "users", users, users - newUsers),
                kpi("Uploads, 7 days", count(n[0]), "vs previous 7", "upload", n[0], n[1]),
                kpi("Data uploaded, 7 days", FileService.humanSize(b[0]), "vs previous 7", "folder", b[0], b[1]),
                new Kpi("Completed transfers", count(completed), count(queued) + " queued", "check", null, false));
    }

    public record HeatCell(long count, int level) { }
    public record HeatRow(String label, List<HeatCell> cells) { }
    public record Heatmap(List<HeatRow> rows, long morning, long afternoon, long night) { }

    /** Uploads of the last 28 days by weekday (Sunday first) and 4-hour block. */
    public Heatmap heatmap() {
        long[][] n = new long[6][7];
        long max = 0, morning = 0, afternoon = 0, total = 0;
        for (var t : dao.uploadTimes(since(28))) {
            int h = t.getHour();
            long v = ++n[h / 4][t.getDayOfWeek().getValue() % 7];
            max = Math.max(max, v);
            total++;
            if (h >= 5 && h < 12) morning++;
            else if (h >= 12 && h < 17) afternoon++;
        }
        String[] labels = {"12am", "4am", "8am", "12pm", "4pm", "8pm"};
        List<HeatRow> rows = new java.util.ArrayList<>();
        for (int r = 0; r < 6; r++) {
            List<HeatCell> cells = new java.util.ArrayList<>();
            for (long v : n[r]) cells.add(new HeatCell(v, v == 0 ? 0 : (int) Math.ceil(v * 3.0 / max)));
            rows.add(new HeatRow(labels[r], cells));
        }
        long m = total == 0 ? 0 : Math.round(morning * 100.0 / total);
        long a = total == 0 ? 0 : Math.round(afternoon * 100.0 / total);
        return new Heatmap(rows, m, a, total == 0 ? 0 : Math.max(0, 100 - m - a));
    }

    /** {last 7 days, the 7 before them}. */
    private static long[] twoWeeks(Map<LocalDate, Long> perDay) {
        LocalDate start = LocalDate.now().minusDays(TREND_DAYS - 1L);
        long[] sums = new long[2];
        perDay.forEach((day, v) -> sums[day.isBefore(start) ? 1 : 0] += v);
        return sums;
    }

    /** No percentage when there is nothing earlier to compare with. */
    private static Kpi kpi(String title, String value, String note, String icon, long now, long before) {
        String change = before <= 0 ? null
                : String.format(java.util.Locale.ENGLISH, "%+.1f%%", (now - before) * 100.0 / before);
        return new Kpi(title, value, note, icon, change, now < before);
    }

    private static String count(long n) {
        return String.format(java.util.Locale.ENGLISH, "%,d", n);
    }

    public WidgetResult<HealthView> health() {
        SystemHealth.Reading r = SystemHealth.read(storage);
        Meter cpu = r.cpuPercent() < 0
                ? new Meter("CPU", false, 0, "Not available", "ok")
                : meter("CPU", r.cpuPercent(), r.cores() + (r.cores() == 1 ? " core" : " cores"));
        int mem = SystemHealth.percent(r.memoryUsed(), r.memoryTotal());
        Meter memory = mem < 0 ? new Meter("Memory", false, 0, "Not available", "ok")
                : meter("Memory", mem, FileService.humanSize(r.memoryUsed()) + " of " + FileService.humanSize(r.memoryTotal()));
        int disk = SystemHealth.percent(r.diskUsed(), r.diskTotal());
        Meter space = disk < 0 ? new Meter("Storage disk", false, 0, "Not available", "ok")
                : meter("Storage disk", disk, FileService.humanSize(r.diskTotal() - r.diskUsed()) + " free of " + FileService.humanSize(r.diskTotal()));
        if (!cpu.known() && !memory.known() && !space.known()) return WidgetResult.empty();
        return WidgetResult.ok(new HealthView(List.of(cpu, memory, space), SystemHealth.uptimeText(r.uptimeSeconds()), r.cores()));
    }

    private static Meter meter(String label, int percent, String detail) {
        return new Meter(label, true, percent, detail, percent >= 90 ? "danger" : percent >= 75 ? "warn" : "ok");
    }

    public WidgetResult<Periods<TrendBars.Chart>> uploadTrend() {
        return charts(dao.uploadsPerDay(since(30)), 1, "");
    }

    public WidgetResult<Periods<TrendBars.Chart>> volumeTrend() {
        return charts(dao.bytesPerDay(since(30)), 1024 * 1024, " MB");
    }

    private WidgetResult<Periods<TrendBars.Chart>> charts(Map<LocalDate, Long> perDay, long unit, String suffix) {
        if (perDay.isEmpty()) return WidgetResult.empty();
        LocalDate today = LocalDate.now();
        return WidgetResult.ok(new Periods<>(TrendBars.build(today, TREND_DAYS, perDay, unit, suffix),
                TrendBars.build(today, 30, perDay, unit, suffix)));
    }

    public WidgetResult<Periods<List<UploaderRow>>> topUploaders() {
        List<UploaderRow> month = uploaders(30);
        return month.isEmpty() ? WidgetResult.empty()
                : WidgetResult.ok(new Periods<>(uploaders(TREND_DAYS), month));
    }

    private List<UploaderRow> uploaders(int days) {
        return dao.topUploaders(since(days)).stream()
                .map(u -> new UploaderRow(u.name(), count(u.files()), FileService.humanSize(u.bytes()))).toList();
    }

    private static java.time.LocalDateTime since(int days) {
        return LocalDate.now().minusDays(days - 1L).atStartOfDay();
    }

    /** The latest uploads of everyone, including ones since deleted or replaced (shown with their status). */
    public WidgetResult<List<RecentUpload>> recentUploads() {
        var filter = new FileDAO.HistoryFilter(null, null, null, null, null, null, "date", false, Stamp.PREFIX_LENGTH + 1);
        List<RecentUpload> rows = fileDAO.searchHistory(filter, RECENT, 0).stream().map(DashboardWidgetService::recent).toList();
        return rows.isEmpty() ? WidgetResult.empty() : WidgetResult.ok(rows);
    }

    private static RecentUpload recent(FileUpload f) {
        String status = f.getStatus();
        String badge = FileDAO.UPLOADED.equals(status) ? "ok" : FileDAO.DELETED.equals(status) ? "danger" : "warn";
        return new RecentUpload(FileService.fileNameOf(f.getFilename()), f.getUploadedBy(),
                FileService.whenText(f.getUploadTime()), FileService.humanSize(f.getFileSize()),
                status.charAt(0) + status.substring(1).toLowerCase(), badge);
    }

    /** People with a live session that has done something within the idle time-out. */
    public WidgetResult<ActiveUsers> activeUsers() {
        long cutoff = System.currentTimeMillis() - idleMillis;
        Set<String> names = new TreeSet<>(String.CASE_INSENSITIVE_ORDER);
        for (Object principal : sessionRegistry.getAllPrincipals()) {
            for (SessionInformation session : sessionRegistry.getAllSessions(principal, false)) {
                if (session.getLastRequest().getTime() >= cutoff) {
                    names.add(nameOf(principal));
                    break;
                }
            }
        }
        if (names.isEmpty()) return WidgetResult.empty();
        List<String> shown = names.stream().limit(NAMES_SHOWN).toList();
        return WidgetResult.ok(new ActiveUsers(names.size(), shown, names.size() - shown.size()));
    }

    private static String nameOf(Object principal) {
        if (principal instanceof UserDetails user) return user.getUsername();
        if (principal instanceof Principal named) return named.getName();
        return "(unknown)";          // never print the object itself: it could contain more than a name
    }
}