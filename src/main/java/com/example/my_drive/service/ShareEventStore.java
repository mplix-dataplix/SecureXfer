package com.example.my_drive.service;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.format.DateTimeFormatter;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Writes and reads share event files (share_&lt;time&gt;_&lt;uuid&gt;.evt) in one folder.
 * Plain Java on purpose (no Spring), so it can be tested on its own.
 *
 * A file is written under a .tmp name, flushed to disk, then renamed. A reader therefore sees either
 * a complete .evt or nothing. The file name is only a time and a random id, never user text.
 */
public final class ShareEventStore {

    public static final String VERSION = "1";

    /** What one share event says. Dates are ISO-8601 with offset. */
    public record ShareEvent(String source, String destination, String username, String recipient,
                             OffsetDateTime timestamp) { }

    /** The file exists but is damaged or incomplete. */
    public static class InvalidEventException extends IOException {
        public InvalidEventException(String message) { super(message); }
    }

    private static final DateTimeFormatter NAME_TIME = DateTimeFormatter.ofPattern("uuuuMMdd'T'HHmmssSSS");

    private final Path dir;

    /** Creates the folder if needed and proves it can be written to; throws IllegalStateException if not. */
    public ShareEventStore(Path dir) {
        this.dir = dir.toAbsolutePath().normalize();
        try {
            Files.createDirectories(this.dir);
            Files.delete(Files.createTempFile(this.dir, ".probe", ".tmp"));
            deleteLeftovers();
        } catch (IOException | RuntimeException e) {
            throw new IllegalStateException("The share event folder " + this.dir + " cannot be used: " + e, e);
        }
    }

    public Path directory() {
        return dir;
    }

    /** Writes one event. Throws IOException (nothing left behind) if it cannot be saved. */
    public Path write(ShareEvent e) throws IOException {
        check(e);
        String name = "share_" + NAME_TIME.format(LocalDateTime.now()) + "_" + UUID.randomUUID() + ".evt";
        Path target = dir.resolve(name);
        Path tmp = dir.resolve(name + ".tmp");
        byte[] bytes = render(e).getBytes(StandardCharsets.UTF_8);
        try {
            try (FileChannel ch = FileChannel.open(tmp, StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE)) {
                ByteBuffer buf = ByteBuffer.wrap(bytes);
                while (buf.hasRemaining()) ch.write(buf);
                ch.force(true);
            }
            if (Files.exists(target)) throw new IOException("Event file already exists: " + name);
            Files.move(tmp, target, StandardCopyOption.ATOMIC_MOVE);
        } catch (IOException | RuntimeException ex) {
            try { Files.deleteIfExists(tmp); } catch (IOException ignored) { /* best effort */ }
            throw ex;
        }
        return target;
    }

    /** The event file of this name in the folder (never a path outside it). */
    public Path resolve(String fileName) throws IOException {
        Path p = dir.resolve(fileName).normalize();
        if (!p.getParent().equals(dir)) throw new IOException("Not an event file name: " + fileName);
        return p;
    }

    /** Reads one event back. Throws InvalidEventException when it is damaged or any field is missing. */
    public ShareEvent read(Path file) throws IOException {
        List<String> lines;
        try {
            lines = Files.readAllLines(file, StandardCharsets.UTF_8);
        } catch (java.nio.charset.CharacterCodingException e) {
            throw new InvalidEventException("Not valid UTF-8");
        }
        Map<String, String> v = new HashMap<>();
        for (String line : lines) {
            int eq = line.indexOf('=');
            if (eq <= 0) throw new InvalidEventException("Bad line: " + line);
            v.put(line.substring(0, eq), unescape(line.substring(eq + 1)));
        }
        if (!VERSION.equals(v.get("version"))) throw new InvalidEventException("Unknown version");
        for (String key : List.of("source", "destination", "username", "recipient", "timestamp")) {
            String s = v.get(key);
            if (s == null || s.isBlank()) throw new InvalidEventException("Missing " + key);
        }
        OffsetDateTime when;
        try {
            when = OffsetDateTime.parse(v.get("timestamp"));
        } catch (RuntimeException ex) {
            throw new InvalidEventException("Bad timestamp");
        }
        return new ShareEvent(v.get("source"), v.get("destination"), v.get("username"), v.get("recipient"), when);
    }

    /** Finds each readable event by "recipient NUL source". Damaged files are added to damagedOut. */
    public Map<String, Path> index(List<Path> damagedOut) {
        Map<String, Path> found = new HashMap<>();
        try (DirectoryStream<Path> files = Files.newDirectoryStream(dir, "*.evt")) {
            for (Path f : files) {
                try {
                    ShareEvent e = read(f);
                    found.put(key(e.recipient(), e.source()), f);
                } catch (IOException bad) {
                    damagedOut.add(f);
                }
            }
        } catch (IOException e) {
            throw new IllegalStateException("Cannot list " + dir, e);
        }
        return found;
    }

    public static String key(String recipient, String source) {
        return recipient + '\0' + source;
    }

    /* ------------------------------------------------------------------ helpers */

    private void deleteLeftovers() throws IOException {
        try (DirectoryStream<Path> files = Files.newDirectoryStream(dir, "*.tmp")) {
            for (Path f : files) Files.deleteIfExists(f);
        }
    }

    private static void check(ShareEvent e) {
        if (e == null) throw new IllegalArgumentException("No event");
        for (String s : new String[]{e.source(), e.destination(), e.username(), e.recipient()}) {
            if (s == null || s.isBlank() || s.indexOf('\0') >= 0) throw new IllegalArgumentException("Event field is empty");
        }
        if (e.timestamp() == null) throw new IllegalArgumentException("Event has no timestamp");
    }

    private static String render(ShareEvent e) {
        return "version=" + VERSION + "\n"
                + "source=" + escape(e.source()) + "\n"
                + "destination=" + escape(e.destination()) + "\n"
                + "username=" + escape(e.username()) + "\n"
                + "recipient=" + escape(e.recipient()) + "\n"
                + "timestamp=" + DateTimeFormatter.ISO_OFFSET_DATE_TIME.format(e.timestamp()) + "\n";
    }

    /** Only backslash, newline and carriage return need care: a line ends at the first of them. */
    private static String escape(String s) {
        return s.replace("\\", "\\\\").replace("\n", "\\n").replace("\r", "\\r");
    }

    private static String unescape(String s) {
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c != '\\' || i + 1 >= s.length()) { out.append(c); continue; }
            char n = s.charAt(++i);
            out.append(n == 'n' ? '\n' : n == 'r' ? '\r' : n);
        }
        return out.toString();
    }
}