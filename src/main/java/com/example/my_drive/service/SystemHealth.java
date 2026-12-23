
package com.example.my_drive.service;

import com.sun.management.OperatingSystemMXBean;

import java.io.IOException;
import java.lang.management.ManagementFactory;
import java.nio.file.FileStore;
import java.nio.file.Files;
import java.nio.file.Path;

/** Reads CPU, memory and disk use of the server. A value that cannot be read is -1 (CPU) or 0 of 0. */
final class SystemHealth {

    record Reading(int cpuPercent, int cores, long memoryUsed, long memoryTotal,
                   long diskUsed, long diskTotal, long uptimeSeconds) { }

    private SystemHealth() { }

    static Reading read(Path storage) {
        OperatingSystemMXBean os = ManagementFactory.getPlatformMXBean(OperatingSystemMXBean.class);
        double load = os.getCpuLoad();                                    // 0.0 to 1.0, negative if unknown
        int cpu = load < 0 ? -1 : (int) Math.round(load * 100);

        long memoryTotal = os.getTotalMemorySize();
        long memoryUsed = memoryTotal - availableMemory(os);

        long diskTotal = 0;
        long diskUsed = 0;
        try {
            Path path = storage.toAbsolutePath();
            while (path.getParent() != null && !Files.exists(path)) path = path.getParent();   // not created yet
            FileStore store = Files.getFileStore(path);
            diskTotal = store.getTotalSpace();
            diskUsed = diskTotal - store.getUsableSpace();
        } catch (IOException unreadable) {
            // left as 0 of 0: the card shows "Not available"
        }

        long uptime = ManagementFactory.getRuntimeMXBean().getUptime() / 1000;
        return new Reading(cpu, os.getAvailableProcessors(), memoryUsed, memoryTotal, diskUsed, diskTotal, uptime);
    }

    /** Linux counts file cache as used, so MemAvailable is the truer figure where it exists. */
    private static long availableMemory(OperatingSystemMXBean os) {
        try {
            for (String line : Files.readAllLines(Path.of("/proc/meminfo"))) {
                if (line.startsWith("MemAvailable:")) {
                    return Long.parseLong(line.replaceAll("\\D", "")) * 1024;
                }
            }
        } catch (IOException | NumberFormatException notLinux) {
            // fall through
        }
        return os.getFreeMemorySize();
    }

    /** Whole percent, or -1 when there is no total to compare with. */
    static int percent(long used, long total) {
        return total <= 0 ? -1 : (int) Math.round(used * 100.0 / total);
    }

    /** "3 d 4 h", "4 h 12 min" or "12 min". */
    static String uptimeText(long seconds) {
        long days = seconds / 86_400;
        long hours = seconds % 86_400 / 3_600;
        long minutes = seconds % 3_600 / 60;
        if (days > 0) return days + " d " + hours + " h";
        if (hours > 0) return hours + " h " + minutes + " min";
        return minutes + " min";
    }
}