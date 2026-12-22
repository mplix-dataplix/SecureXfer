package com.example.my_drive.service;

import com.example.my_drive.service.ShareEventStore.InvalidEventException;
import com.example.my_drive.service.ShareEventStore.ShareEvent;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.junit.jupiter.api.Assertions.*;

/** Tests of the event files on their own (no Spring, no database). */
class ShareEventStoreTest {

    private static Path newDir() throws IOException {
        return Files.createTempDirectory("share-events-").resolve("events");
    }

    private static ShareEvent event(String source) {
        return new ShareEvent(source, "/data/bob/out", "alice", "bob", OffsetDateTime.now());
    }

    private static List<String> names(Path dir, String glob) throws IOException {
        List<String> out = new ArrayList<>();
        try (DirectoryStream<Path> s = Files.newDirectoryStream(dir, glob)) {
            s.forEach(p -> out.add(p.getFileName().toString()));
        }
        return out;
    }

    @Test
    void createsMissingFolderAndWritesReadableFile() throws Exception {
        Path dir = newDir();
        assertFalse(Files.exists(dir));
        ShareEventStore store = new ShareEventStore(dir);
        assertTrue(Files.isDirectory(dir));

        ShareEvent e = event("/data/alice/in/20260101_000000_000001_report.pdf");
        Path file = store.write(e);
        assertTrue(file.getFileName().toString().matches("share_\\d{8}T\\d{9}_[0-9a-f-]{36}\\.evt"));
        assertEquals(e.source(), store.read(file).source());
        assertEquals("/data/bob/out", store.read(file).destination());
        assertEquals("alice", store.read(file).username());
        assertEquals("bob", store.read(file).recipient());
        assertEquals(e.timestamp().toInstant(), store.read(file).timestamp().toInstant());
        assertEquals(0, names(dir, "*.tmp").size());
    }

    @Test
    void oddCharactersComeBackExactly() throws Exception {
        ShareEventStore store = new ShareEventStore(newDir());
        String[] tricky = {
                "/data/alice/in/my file (1).pdf", "/data/alice/in/caf\u00e9 \u4e2d\u6587.txt",
                "/data/a=b:c/in/x=y.txt", "C:\\data\\alice\\in\\x.txt",
                "/data/line1\nline2/x", "/data/cr\rlf/x", "/data/back\\nslash/x", " lead and trail ",
                "/data/alice/../../etc/passwd", "version=9\nsource=evil"};
        for (String s : tricky) {
            Path f = store.write(event(s));
            assertEquals(s, store.read(f).source());
            assertEquals(store.directory(), f.getParent());       // never outside the folder
        }
    }

    @Test
    void userTextCannotChangeTheFileNameOrPlace() throws Exception {
        ShareEventStore store = new ShareEventStore(newDir());
        ShareEvent evil = new ShareEvent("/x", "/y", "../../evil", "../bob", OffsetDateTime.now());
        Path f = store.write(evil);
        assertEquals(store.directory(), f.getParent());
        assertFalse(f.getFileName().toString().contains("evil"));
        assertEquals("../../evil", store.read(f).username());
    }

    @Test
    void twoHundredAtOnceGiveTwoHundredFiles() throws Exception {
        ShareEventStore store = new ShareEventStore(newDir());
        ExecutorService pool = Executors.newFixedThreadPool(32);
        List<Future<Path>> jobs = new ArrayList<>();
        for (int i = 0; i < 200; i++) {
            String src = "/data/alice/in/file" + i;
            Callable<Path> c = () -> store.write(event(src));
            jobs.add(pool.submit(c));
        }
        Set<Path> files = new HashSet<>();
        Set<String> sources = new HashSet<>();
        for (Future<Path> j : jobs) {
            Path p = j.get();
            files.add(p);
            sources.add(store.read(p).source());
        }
        pool.shutdown();
        assertEquals(200, files.size());
        assertEquals(200, sources.size());                 // each file holds its own share
        assertEquals(200, names(store.directory(), "*.evt").size());
        assertEquals(0, names(store.directory(), "*.tmp").size());
    }

    @Test
    void emptyOrMissingFieldIsNeverWritten() throws Exception {
        ShareEventStore store = new ShareEventStore(newDir());
        OffsetDateTime now = OffsetDateTime.now();
        assertThrows(IllegalArgumentException.class, () -> store.write(new ShareEvent("", "/d", "a", "b", now)));
        assertThrows(IllegalArgumentException.class, () -> store.write(new ShareEvent("/s", null, "a", "b", now)));
        assertThrows(IllegalArgumentException.class, () -> store.write(new ShareEvent("/s", "/d", "  ", "b", now)));
        assertThrows(IllegalArgumentException.class, () -> store.write(new ShareEvent("/s", "/d", "a", "", now)));
        assertThrows(IllegalArgumentException.class, () -> store.write(new ShareEvent("/s", "/d", "a", "b", null)));
        assertThrows(IllegalArgumentException.class, () -> store.write(new ShareEvent("/s\0x", "/d", "a", "b", now)));
        assertEquals(0, names(store.directory(), "*").size());
    }

    @Test
    void folderThatStopsWorkingMakesWriteFailWithNothingLeftBehind() throws Exception {
        Path dir = newDir();
        ShareEventStore store = new ShareEventStore(dir);
        Files.delete(dir);
        Files.writeString(dir, "now a plain file");        // the folder is gone: writing must fail
        assertThrows(IOException.class, () -> store.write(event("/data/alice/in/a.txt")));
        assertTrue(Files.isRegularFile(dir));
    }

    @Test
    void folderThatCannotBeCreatedStopsStartup() throws Exception {
        Path blocker = Files.createTempFile("blocker", ".txt");
        assertThrows(IllegalStateException.class, () -> new ShareEventStore(blocker.resolve("events")));
    }

    @Test
    void leftoverTmpFilesAreCleanedAtStartupButEventsStay() throws Exception {
        Path dir = newDir();
        ShareEventStore first = new ShareEventStore(dir);
        Path keep = first.write(event("/data/alice/in/a.txt"));
        Files.writeString(dir.resolve("share_20260101T000000000_x.evt.tmp"), "half");
        new ShareEventStore(dir);
        assertEquals(0, names(dir, "*.tmp").size());
        assertTrue(Files.exists(keep));
    }

    @Test
    void damagedAndIncompleteFilesAreRejectedAndListed() throws Exception {
        ShareEventStore store = new ShareEventStore(newDir());
        Path good = store.write(event("/data/alice/in/good.txt"));
        Path dir = store.directory();
        Files.writeString(dir.resolve("share_a.evt"), "");                                           // empty
        Files.writeString(dir.resolve("share_b.evt"), "version=1\nsource=/s\n");                      // missing fields
        Files.writeString(dir.resolve("share_c.evt"), "garbage without equals sign\n");
        Files.writeString(dir.resolve("share_d.evt"), "version=2\nsource=/s\ndestination=/d\nusername=a\nrecipient=b\ntimestamp=2026-01-01T00:00:00Z\n");
        Files.writeString(dir.resolve("share_e.evt"), "version=1\nsource=/s\ndestination=/d\nusername=a\nrecipient=b\ntimestamp=yesterday\n");
        Files.write(dir.resolve("share_f.evt"), new byte[]{(byte) 0xff, (byte) 0xfe, 0x00, (byte) 0x80});
        for (String bad : List.of("share_a.evt", "share_b.evt", "share_c.evt", "share_d.evt", "share_e.evt", "share_f.evt")) {
            assertThrows(InvalidEventException.class, () -> store.read(dir.resolve(bad)));
        }
        List<Path> damaged = new ArrayList<>();
        var index = store.index(damaged);
        assertEquals(6, damaged.size());
        assertEquals(1, index.size());
        assertEquals(good, index.get(ShareEventStore.key("bob", "/data/alice/in/good.txt")));
    }

    @Test
    void resolveRefusesNamesOutsideTheFolder() throws Exception {
        ShareEventStore store = new ShareEventStore(newDir());
        assertThrows(IOException.class, () -> store.resolve("../other.evt"));
        assertThrows(IOException.class, () -> store.resolve("/etc/passwd"));
        assertEquals(store.directory(), store.resolve("share_ok.evt").getParent());
    }

    @Test
    void settingMissingBlankOrInsideStorageStopsStartup() throws Exception {
        assertThrows(IllegalStateException.class, () -> ShareEventConfig.create(null, "uploads"));
        assertThrows(IllegalStateException.class, () -> ShareEventConfig.create("   ", "uploads"));
        assertThrows(IllegalStateException.class, () -> ShareEventConfig.create("uploads/events", "uploads"));
        assertThrows(IllegalStateException.class, () -> ShareEventConfig.create("uploads", "uploads"));
        Path ok = newDir();
        assertTrue(Files.isDirectory(ShareEventConfig.create(ok.toString(), "uploads").directory()));
    }
}