package com.example.my_drive.service;

import com.example.my_drive.dao.FileDAO;
import com.example.my_drive.dao.ShareDAO;
import com.example.my_drive.dao.UserDAO;
import com.example.my_drive.model.DriveItem;
import com.example.my_drive.model.DriveView;
import com.example.my_drive.model.FileUpload;
import com.example.my_drive.model.Role;
import com.example.my_drive.model.Stamp;
import com.example.my_drive.model.User;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.core.io.Resource;
import org.springframework.core.io.UrlResource;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/**
 * Files live on disk as   uploads/&lt;username&gt;/in | out | auto   (and, if you upload there, the top level).
 * Every file is stored as   &lt;folders&gt;/yyyyMMdd_HHmmss_SSSSSS_&lt;name&gt;   where the timestamp is the file's
 * upload_timestamp in the files table.
 *
 * The drive has no folder table: a folder exists because files exist under its path. A browsing key is simply
 * the path below the account folder, with "/" between parts:
 *   ""                  the top level: the folders in, out, auto, plus whatever is uploaded right here
 *   "in"                the top of in (same for out and auto)
 *   "in/Photos/2024"    a folder inside it
 *   "Photos"            a folder uploaded at the top level
 */
@Service
public class FileService {

    private static final Logger log = LoggerFactory.getLogger(FileService.class);

    public static final String AREA_IN = "in";
    public static final String AREA_OUT = "out";
    public static final String AREA_AUTO = "auto";
    /** The top level of the account folder, next to in / out / auto. Its browsing key is "". */
    public static final String AREA_ROOT = "";

    private static final String STATUS_UPLOADED = "UPLOADED";
    private static final int MAX_NAME_LENGTH = 255 - Stamp.PREFIX_LENGTH;   // the timestamp prefix is added to it
    private static final int MAX_DIRECTORY_LENGTH = 500;
    private static final int MAX_PATH_LENGTH = 700;                          // = size of files.filename
    private static final DateTimeFormatter WHEN =
            DateTimeFormatter.ofPattern("dd MMM yyyy, HH:mm", Locale.ENGLISH);

    /** Names Windows refuses for a folder, with or without an extension. */
    private static final Set<String> RESERVED_NAMES = Set.of(
            "con", "prn", "aux", "nul",
            "com1", "com2", "com3", "com4", "com5", "com6", "com7", "com8", "com9",
            "lpt1", "lpt2", "lpt3", "lpt4", "lpt5", "lpt6", "lpt7", "lpt8", "lpt9");

    public record Download(Resource resource, String fileName, String contentType) { }

    /** A folder and the files under it. folderPath is the folder's full path on the server, with "/". */
    public record FolderZip(String zipName, String folderPath, List<FileUpload> files) { }

    /**
     * directory is relative to the account folder. folderKey is the uploaded top folder this file belongs to
     * (also relative, "in/Photos"), or null for a single file.
     */
    private record Pending(MultipartFile file, String fileName, String directory, String folderKey) { }

    /** The row of an uploaded folder in the files table: its timestamp, its path (ending in "/"), and whether we just made it. */
    private record FolderRef(LocalDateTime stamp, String path, boolean created) { }

    /** Two files of one folder upload arriving together must not make two rows for the folder. */
    private final Object folderLock = new Object();

    /** A saved file and its path below the account folder ("in/Photos/&lt;stored name&gt;"). */
    private record Entry(FileUpload file, String rel) { }

    private final FileDAO fileDAO;
    private final ShareDAO shareDAO;
    private final UserDAO userDAO;
    private final Path storageRoot;
    private final String inDirName;
    private final String outDirName;
    private final String autoDirName;

    /** One-off clean-up, off by default: set app.cleanup.below-min-size=true, start once, then turn it off. */
    @Value("${app.cleanup.below-min-size:false}")
    private boolean cleanupBelowMinSize;

    public FileService(FileDAO fileDAO, ShareDAO shareDAO, UserDAO userDAO,
                       @Value("${file.storage.location:uploads}") String storageLocation,
                       @Value("${file.upload-indir:in}") String inDir,
                       @Value("${file.upload-outdir:out}") String outDir,
                       @Value("${file.upload-autodir:auto}") String autoDir) {
        this.fileDAO = fileDAO;
        this.shareDAO = shareDAO;
        this.userDAO = userDAO;
        this.storageRoot = Paths.get(storageLocation).toAbsolutePath().normalize();
        this.inDirName = cleanDirName(inDir, AREA_IN);
        this.outDirName = cleanDirName(outDir, AREA_OUT);
        this.autoDirName = cleanDirName(autoDir, AREA_AUTO);
    }

    /* ------------------------------------------------- account folders on disk */

    /** Usernames become folder names, so a few extra rules apply on top of the normal ones. */
    public static boolean isSafeUsername(String name) {
        if (name == null || name.isEmpty()) return false;
        if (name.startsWith(".") || name.endsWith(".")) return false;      // "..", "abc." are unsafe on Windows
        int dot = name.indexOf('.');
        String stem = dot < 0 ? name : name.substring(0, dot);
        return !RESERVED_NAMES.contains(stem.toLowerCase(Locale.ROOT));
    }

    /**
     * Creates uploads/username/in and out for everyone, and auto for admins only.
     * Best effort: a problem is logged, not thrown.
     */
    public void ensureUserFolders(String username, Role role) {
        try {
            Path root = userRoot(username);
            Files.createDirectories(root.resolve(inDirName));
            Files.createDirectories(root.resolve(outDirName));
            if (role == Role.ADMIN) {
                Files.createDirectories(root.resolve(autoDirName));
            }
        } catch (IOException | RuntimeException e) {
            log.warn("Could not create the folders of {}", username, e);
        }
    }

    /** The full paths of a new account's in and out folders, as saved in the users table: { in, out }. */
    public String[] accountPaths(String username) {
        try {
            Path root = userRoot(username);
            return new String[]{root.resolve(inDirName).toString(), root.resolve(outDirName).toString()};
        } catch (IOException e) {
            throw new IllegalArgumentException("Invalid storage location", e);
        }
    }

    /**
     * Brings an account's folders in line with its role and saves the full in / out paths in the users
     * table. Admins get auto; for everyone else an empty auto folder is removed (one that still holds
     * files is left alone and logged). Safe to run again.
     */
    public void syncUserFolders(String userId) {
        User user = userDAO.findById(userId);
        if (user == null) return;
        try {
            Path root = userRoot(user.getUsername());
            ensureUserFolders(user.getUsername(), user.getRole());
            if (user.getRole() != Role.ADMIN) removeAutoFolder(user.getUsername(), root);

            String in = root.resolve(inDirName).toString();
            String out = root.resolve(outDirName).toString();
            if (!in.equals(user.getInPath()) || !out.equals(user.getOutPath())) {
                userDAO.updatePaths(userId, in, out);
            }
        } catch (IOException | RuntimeException e) {
            log.warn("Could not sync the folders of {}", user.getUsername(), e);
        }
    }

    /** Removes uploads/username/auto when it holds no files. */
    private void removeAutoFolder(String username, Path root) {
        Path auto = root.resolve(autoDirName);
        if (!Files.isDirectory(auto)) return;
        try {
            boolean hasFiles;
            try (Stream<Path> walk = Files.walk(auto)) {
                hasFiles = walk.anyMatch(Files::isRegularFile);
            }
            if (hasFiles) {
                log.warn("{} is not an admin, but its auto folder still holds files, so it was left in place: {}",
                        username, auto);
                return;
            }
            deleteTree(auto);
            log.info("Removed the empty auto folder of {} (not an admin)", username);
        } catch (IOException | RuntimeException e) {
            log.warn("Could not remove the auto folder of {}", username, e);
        }
    }

    private Role roleOf(String userId) {
        User user = userDAO.findById(userId);
        return user == null ? Role.USER : user.getRole();
    }

    private boolean isAdmin(String userId) {
        return roleOf(userId) == Role.ADMIN;
    }

    /**
     * Renames uploads/oldName to uploads/newName and fixes the saved paths in files and shares.
     * (The username columns follow by themselves: they are foreign keys with ON UPDATE CASCADE.)
     * Returns an error message, or null.
     */
    public String renameUserStorage(String userId, String oldName, String newName) {
        if (!isSafeUsername(newName)) return "That username can't be used. Choose another.";
        try {
            Path from = userRoot(oldName);
            Path to = userRoot(newName);
            if (Files.exists(to)) return "That username can't be used right now: its storage folder already exists.";
            if (Files.exists(from)) {
                Files.move(from, to);
                String oldPrefix = slashed(from) + "/";
                String newPrefix = slashed(to) + "/";
                fileDAO.rewritePathPrefix(oldPrefix, newPrefix);
                shareDAO.rewritePathPrefix(oldPrefix, newPrefix);
            }
            ensureUserFolders(newName, roleOf(userId));
            return null;
        } catch (IOException | RuntimeException e) {
            log.error("Could not rename the storage folder {} to {}", oldName, newName, e);
            return "Could not rename the storage folder. Please try again.";
        }
    }

    public void deleteUserStorage(String userId, String username) {
        try {
            deleteTree(userRoot(username));
        } catch (IOException | RuntimeException e) {
            log.warn("Could not remove the storage of {}", username, e);
        }
    }

    private void deleteTree(Path dir) throws IOException {
        if (!Files.exists(dir)) return;
        try (Stream<Path> paths = Files.walk(dir)) {
            paths.sorted(Comparator.reverseOrder()).forEach(path -> {   // files before their folders
                try {
                    Files.delete(path);
                } catch (IOException e) {
                    log.warn("Could not remove {}", path, e);
                }
            });
        }
    }

    /** On start-up: gives every account its folders (auto for admins only) and saves their paths. Safe to run again. */
    @EventListener(ApplicationReadyEvent.class)
    @Order(Ordered.HIGHEST_PRECEDENCE)      // before ShareQueue picks up waiting shares
    public void prepareStorage() {
        for (String[] account : userDAO.findAllIdAndUsername()) {
            try {
                syncUserFolders(account[0]);
            } catch (RuntimeException e) {
                log.warn("Could not prepare the storage of {}", account[1], e);
            }
        }
        if (cleanupBelowMinSize) removeFilesBelowMinSize();
    }

    /**
     * Deletes every file smaller than its owner's minimum size (users.min_size, 1 KB by default):
     * the file on disk, and its row is kept and marked DELETED (like any other delete).
     */
    private void removeFilesBelowMinSize() {
        int removed = 0;
        for (String[] account : userDAO.findAllIdAndUsername()) {
            User user = userDAO.findById(account[0]);
            Path root = user == null ? null : rootOrNull(user.getUsername());
            if (root == null) continue;
            for (FileUpload file : fileDAO.findSmallerThan(user.getUsername(), user.getMinSize())) {
                if (deleteStored(file, root)) {
                    log.info("Deleted {} ({} bytes) of {}: below the minimum size of {} bytes",
                            fileNameOf(file.getFilename()), file.getFileSize(), user.getUsername(), user.getMinSize());
                    removed++;
                }
            }
            retireEmptyFolders(user.getUsername());
        }
        log.info("Clean-up finished: {} file(s) below the minimum size deleted", removed);
    }

    /* ------------------------------------------------------------ sharing = copying */

    /**
     * Copies a shared file or folder from the sender's drive into the recipient's out folder, as the
     * recipient's own files (they can open, download, share and delete them like any other).
     * Nothing is left half-done: if one file fails, the copies made so far are removed again.
     *
     * @param stamp      the share's upload_timestamp (the file, or for a folder one file inside it)
     * @param sourcePath the share's filename (the file, or the folder, as a full path)
     */
    public void copyToOut(String sender, String recipient, LocalDateTime stamp, String sourcePath, boolean folder)
            throws IOException {
        Path recipientRoot = userRoot(recipient);
        Path outDir = recipientRoot.resolve(outDirName);
        List<Path> made = new ArrayList<>();
        FolderRef folderRow = null;
        try {
            if (!folder) {
                FileUpload source = fileDAO.findByUploadedByAndTimestamp(sender, stamp);
                if (source == null) throw new IOException("File not found");
                copyOne(source, outDir, recipient, "", made);
            } else {
                FolderZip zip = folderOf(sender, sourcePath);
                String prefix = zip.folderPath() + "/";
                // the copied folder is one row in the recipient's history, like an uploaded folder
                folderRow = openFolder(recipientRoot, recipient, null, join(outDirName, zip.zipName()));
                long total = 0;
                for (FileUpload source : zip.files()) {
                    String rest = source.getFilename().substring(prefix.length());
                    int slash = rest.lastIndexOf('/');
                    String directory = slash < 0 ? zip.zipName() : zip.zipName() + "/" + rest.substring(0, slash);
                    copyOne(source, outDir, recipient, directory, made);
                    total += source.getFileSize();
                }
                fileDAO.addToSize(recipient, folderRow.stamp(), total);
            }
        } catch (IOException | RuntimeException e) {
            for (Path copy : made) {
                try {
                    Files.deleteIfExists(copy);
                    removeEmptyParents(copy.getParent(), recipientRoot);
                } catch (IOException ignored) {
                    // best effort
                }
                fileDAO.deleteByUploadedByAndFilename(recipient, slashed(copy));
            }
            dropEmptyNewFolder(recipient, folderRow);
            throw e;
        }
    }

    private void copyOne(FileUpload source, Path outDir, String recipient, String directoryBelowOut, List<Path> made)
            throws IOException {
        Path from = locate(source);
        if (from == null) throw new IOException("File is missing on disk");

        Path directory = directoryBelowOut.isEmpty() ? outDir : outDir.resolve(directoryBelowOut).normalize();
        if (!directory.startsWith(outDir)) throw new IOException("Invalid destination directory");

        LocalDateTime stamp = Stamp.next();
        String storedName = Stamp.prefix(stamp) + Stamp.displayName(from.getFileName().toString());
        Path destination = directory.resolve(storedName).normalize();
        if (!destination.startsWith(outDir)) throw new IOException("Invalid file destination");
        if (slashed(destination).length() > MAX_PATH_LENGTH) throw new IOException("Path is too long");

        Files.createDirectories(directory);
        Files.copy(from, destination);
        made.add(destination);

        if (fileDAO.save(newRow(stamp, slashed(destination), null, recipient, source.getFileSize())) != 1) {
            throw new IOException("File information could not be saved");
        }
    }

    /* ------------------------------------------------------------------ upload */

    /** Loose files, into the open folder (parentKey) or the top level (blank parentKey). */
    public int uploadFiles(List<MultipartFile> files, String userId, String ip, String parentKey)
            throws IOException {
        String directory = uploadTarget(userId, parentKey);
        List<Pending> pending = new ArrayList<>();
        if (files != null) {
            for (MultipartFile file : files) {
                if (isUnnamed(file)) continue;
                String name = file.getOriginalFilename().replace('\\', '/');
                name = name.substring(name.lastIndexOf('/') + 1);
                pending.add(new Pending(file, checkName(name), directory, null));
            }
        }
        return storeAll(pending, userId, ip);
    }

    /** A chosen folder: the browser sends each file with its path ("Folder/sub/file.txt"). */
    public int uploadFolder(List<MultipartFile> files, String userId, String ip, String parentKey)
            throws IOException {
        String parent = uploadTarget(userId, parentKey);
        List<Pending> pending = new ArrayList<>();
        if (files != null) {
            for (MultipartFile file : files) {
                if (isUnnamed(file)) continue;
                String path = safePath(file.getOriginalFilename());
                int slash = path.lastIndexOf('/');
                String directory = join(parent, slash < 0 ? "" : path.substring(0, slash));
                if (directory.length() > MAX_DIRECTORY_LENGTH) {
                    throw new IllegalArgumentException("Folder path is too long.");
                }
                pending.add(new Pending(file, checkName(path.substring(slash + 1)), directory, topFolderKey(parent, path)));
            }
        }
        if (parent.isEmpty()) {
            for (Pending p : pending) rejectReservedName(p.directory());
        }
        return storeAll(pending, userId, ip);
    }

    /** One file, sent by the background uploader. A folder upload sends "Folder/sub/file.txt" names. */
    public void uploadOne(MultipartFile file, String userId, String ip, String parentKey, boolean overwrite)
            throws IOException {
        if (isUnnamed(file)) throw new IllegalArgumentException("Select a file.");
        String parent = uploadTarget(userId, parentKey);

        String path = safePath(file.getOriginalFilename());
        int slash = path.lastIndexOf('/');
        String directory = join(parent, slash < 0 ? "" : path.substring(0, slash));
        if (directory.length() > MAX_DIRECTORY_LENGTH) {
            throw new IllegalArgumentException("Folder path is too long.");
        }
        if (parent.isEmpty()) rejectReservedName(directory);
        String name = checkName(path.substring(slash + 1));
        enforceLimits(userDAO.findById(userId), name, file.getSize());
        store(new Pending(file, name, directory, topFolderKey(parent, path)),
                userRootFor(userId), usernameFor(userId), ip, overwrite);
    }

    /** Which of these names (relative to parentKey; folder uploads carry their path) already exist as live files. */
    public List<String> findConflicts(String userId, String parentKey, List<String> names) {
        String parent = uploadTarget(userId, parentKey);
        String username = usernameFor(userId);
        Path root = userRootFor(userId);
        List<String> clashes = new ArrayList<>();
        for (String raw : names) {
            try {
                String path = safePath(raw);
                int slash = path.lastIndexOf('/');
                String directory = join(parent, slash < 0 ? "" : path.substring(0, slash));
                if (findExisting(root, username, directory, path.substring(slash + 1)) != null) clashes.add(raw);
            } catch (IllegalArgumentException ignored) {
                // invalid names are rejected by the upload itself
            }
        }
        return clashes;
    }

    /** The live file with this name in this folder, or null. */
    private FileUpload findExisting(Path root, String username, String directory, String fileName) {
        Path dir = directory.isEmpty() ? root : root.resolve(directory).normalize();
        if (!dir.startsWith(root)) return null;
        return fileDAO.findLiveByName(username, slashed(dir) + "/", fileName);
    }

    /** The old version after an overwrite: gone from disk, row kept with status OVERWRITTEN. */
    private boolean retireOverwritten(FileUpload old, Path root) {
        if (!removeFromDisk(old, root)) return false;
        shareDAO.reanchorFolderShares(old.getUploadTimestamp());
        return fileDAO.markOverwritten(old.getUploadedBy(), old.getUploadTimestamp()) == 1;
    }

    /**
     * Where an upload goes, as a folder below the account folder: "" for the top level, an area (in / out /
     * auto) or a folder that exists. This is what lets files be uploaded into any sub folder in the breadcrumbs.
     */
    private String uploadTarget(String userId, String parentKey) {
        String key = cleanKey(parentKey);
        if (key.isEmpty()) return "";
        if (firstSegment(key).equals(autoDirName) && !isAdmin(userId)) throw new IllegalArgumentException("Folder not found.");
        if (!isArea(key) && !Files.isDirectory(userRootFor(userId).resolve(key).normalize())) {
            throw new IllegalArgumentException("Folder not found.");
        }
        return key;
    }

    private void rejectReservedName(String directory) {
        if (directory == null || directory.isEmpty()) return;
        String first = directory.split("/")[0];
        if (isArea(first)) {
            throw new IllegalArgumentException("A folder here can't be called \"" + first + "\": in, out and auto are reserved.");
        }
    }

    private int storeAll(List<Pending> pending, String userId, String ip) throws IOException {
        if (pending.isEmpty()) throw new IllegalArgumentException("Select at least one file.");
        User owner = userDAO.findById(userId);
        for (Pending p : pending) {                       // check every file first, so nothing is half-saved
            try {
                enforceLimits(owner, p.fileName(), p.file().getSize());
            } catch (IllegalArgumentException e) {
                throw new IllegalArgumentException(p.fileName() + ": " + e.getMessage());
            }
        }
        Path root = userRootFor(userId);
        for (Pending p : pending) {                       // this path never overwrites: refuse clashes up front
            if (findExisting(root, owner.getUsername(), p.directory(), p.fileName()) != null) {
                throw new IllegalArgumentException(p.fileName() + ": a file with this name already exists here.");
            }
        }
        for (Pending p : pending) {
            store(p, root, owner.getUsername(), ip, false);
        }
        return pending.size();
    }

    /**
     * Saves one file as &lt;directory&gt;/&lt;timestamp&gt;_&lt;name&gt; and adds its row to the files table.
     * The timestamp is made here, once, and is the file's upload_timestamp from now on.
     */
    private void store(Pending p, Path root, String username, String ip, boolean overwrite) throws IOException {
        Path directory = p.directory().isEmpty() ? root : root.resolve(p.directory()).normalize();
        if (!directory.startsWith(root)) throw new IOException("Invalid destination directory");

        LocalDateTime stamp = Stamp.next();
        Path destination = directory.resolve(Stamp.prefix(stamp) + p.fileName()).normalize();
        if (!destination.startsWith(root)) throw new IOException("Invalid file destination");
        String filename = slashed(destination);
        if (filename.length() > MAX_PATH_LENGTH) throw new IllegalArgumentException("The path is too long.");

        FileUpload existing = findExisting(root, username, p.directory(), p.fileName());   // before the new row exists
        if (existing != null && !overwrite) {
            throw new IllegalArgumentException("A file with this name already exists here.");
        }

        // A file of an uploaded folder: the folder gets its own row (made by the first file), so Upload history
        // can show the folder as one entry.
        FolderRef folder = p.folderKey() == null ? null : openFolder(root, username, abbreviate(ip, 45), p.folderKey());
        try {
            Files.createDirectories(directory);
            try (InputStream in = p.file().getInputStream()) {
                Files.copy(in, destination);
            }
            if (fileDAO.save(newRow(stamp, filename, abbreviate(ip, 45), username, p.file().getSize())) != 1) {
                throw new IOException("File information could not be saved");
            }
            if (existing != null && !retireOverwritten(existing, root)) {
                throw new IOException("The old file could not be replaced");   // the catch below undoes the new copy
            }
            if (folder != null) {
                fileDAO.addToSize(username, folder.stamp(),
                        p.file().getSize() - (existing == null ? 0 : existing.getFileSize()));
            }
        } catch (RuntimeException | IOException e) {
            Files.deleteIfExists(destination);                       // never leave an orphan file on disk
            try {
                fileDAO.deleteByUploadedByAndFilename(username, filename);   // nor a row without its file
                dropEmptyNewFolder(username, folder);
            } catch (RuntimeException ignored) {
                log.warn("Could not undo the database rows of {}", filename);
            }
            throw e;
        }
    }

    /**
     * The first folder of a chosen folder's path ("Photos" in "Photos/2024/a.jpg") below where it was dropped
     * ("in" gives "in/Photos"). Null for a single file.
     */
    private static String topFolderKey(String parent, String path) {
        int slash = path.indexOf('/');
        return slash < 0 ? null : join(parent, path.substring(0, slash));
    }

    /**
     * The files-table row of an uploaded folder (filename = the folder's full path + "/"). If the folder already has
     * a live row (a second upload into the same folder, or the files of one upload arriving one by one) that row is
     * used; otherwise a new one is made.
     */
    private FolderRef openFolder(Path root, String username, String ip, String folderKey) {
        Path folder = root.resolve(folderKey).normalize();
        if (!folder.startsWith(root) || folder.equals(root)) throw new IllegalArgumentException("Invalid folder.");
        String path = slashed(folder) + "/";
        if (path.length() > MAX_PATH_LENGTH) throw new IllegalArgumentException("The path is too long.");
        synchronized (folderLock) {
            FileUpload existing = fileDAO.findLiveFolder(username, path);
            if (existing != null) return new FolderRef(existing.getUploadTimestamp(), path, false);
            LocalDateTime stamp = Stamp.next();
            if (fileDAO.save(newRow(stamp, path, ip, username, 0)) != 1) {
                throw new IllegalStateException("Folder information could not be saved");
            }
            return new FolderRef(stamp, path, true);
        }
    }

    /** Undo: a folder row made for an upload that then failed, before any file of it was kept. */
    private void dropEmptyNewFolder(String username, FolderRef folder) {
        if (folder == null || !folder.created()) return;
        try {
            synchronized (folderLock) {
                if (fileDAO.countLiveFilesUnder(username, folder.path()) == 0) {
                    fileDAO.removeRow(username, folder.stamp());
                }
            }
        } catch (RuntimeException e) {
            log.warn("Could not undo the folder row {}", folder.path(), e);
        }
    }

    /** A folder row is DELETED once none of its files is left (they were deleted one by one, or with the folder). */
    private void retireEmptyFolders(String username) {
        try {
            for (FileUpload folder : fileDAO.findLiveFolders(username)) {
                if (fileDAO.countLiveFilesUnder(username, folder.getFilename()) == 0) {
                    fileDAO.markDeleted(username, folder.getUploadTimestamp());
                }
            }
        } catch (RuntimeException e) {
            log.warn("Could not update the folder rows of {}", username, e);
        }
    }

    private static FileUpload newRow(LocalDateTime stamp, String filename, String ip, String username, long size) {
        FileUpload row = new FileUpload();
        row.setUploadTimestamp(stamp);
        row.setFilename(filename);
        row.setIpAddress(ip);
        row.setUploadedBy(username);
        row.setFileSize(size);
        row.setStatus(STATUS_UPLOADED);
        row.setUploadTime(stamp.truncatedTo(ChronoUnit.SECONDS));
        return row;
    }

    /* ---------------------------------------------------------------- download */

    public Download downloadFile(String uploadId, String userId) throws IOException {
        LocalDateTime stamp = Stamp.parse(uploadId);
        FileUpload file = stamp == null ? null : fileDAO.findByUploadedByAndTimestamp(usernameOf(userId), stamp);
        if (file == null) throw new IOException("File not found");
        return downloadOf(file);
    }

    private Download downloadOf(FileUpload file) throws IOException {
        Path path = locate(file);
        if (path == null) throw new IOException("File is missing on disk");
        return new Download(new UrlResource(path.toUri()), Stamp.displayName(path.getFileName().toString()),
                Files.probeContentType(path));
    }

    /** A folder of your own, with every file under it. */
    public FolderZip prepareFolderZip(String userId, String key) throws IOException {
        String k = cleanKey(key);
        if (k.isEmpty() || isArea(k)) throw new IllegalArgumentException("Folder not found.");
        String username = usernameOf(userId);
        return folderOf(username, slashed(userRoot(username).resolve(k).normalize()));
    }

    /** A folder of the given person, by its full path: every file of theirs under it. */
    public FolderZip folderOf(String username, String folderPath) throws IOException {
        Path root = userRoot(username);
        Path folder = Paths.get(folderPath).toAbsolutePath().normalize();
        if (!folder.startsWith(root) || folder.equals(root)) throw new IOException("Folder not available");
        String prefix = slashed(folder) + "/";
        List<FileUpload> files = fileDAO.findByUploadedBy(username).stream()
                .filter(f -> f.getFilename().startsWith(prefix))
                .sorted(Comparator.comparing(FileUpload::getFilename))
                .toList();
        if (files.isEmpty()) throw new IOException("Folder not found");
        return new FolderZip(folder.getFileName().toString(), slashed(folder), files);
    }

    /** Streams the zip straight to the output, so big folders never sit in memory. */
    public void writeZip(FolderZip zip, OutputStream out) throws IOException {
        String prefix = zip.folderPath() + "/";
        Set<String> used = new HashSet<>();
        try (ZipOutputStream zos = new ZipOutputStream(out)) {
            for (FileUpload f : zip.files()) {
                Path source = locate(f);
                if (source == null) continue;
                String rest = f.getFilename().substring(prefix.length());
                int slash = rest.lastIndexOf('/') + 1;
                String entry = uniqueEntry(used, zip.zipName() + "/" + rest.substring(0, slash)
                        + Stamp.displayName(rest.substring(slash)));
                zos.putNextEntry(new ZipEntry(entry));
                Files.copy(source, zos);
                zos.closeEntry();
            }
        }
    }

    /* ------------------------------------------------------------------ delete */

    /** Returns the folder the file was in (to go back to), or null if it was not found. */
    public String deleteFile(String uploadId, String userId) {
        LocalDateTime stamp = Stamp.parse(uploadId);
        User user = userDAO.findById(userId);
        Path root = user == null ? null : rootOrNull(user.getUsername());
        if (stamp == null || root == null) return null;
        FileUpload file = fileDAO.findByUploadedByAndTimestamp(user.getUsername(), stamp);
        if (file == null || !deleteStored(file, root)) return null;
        retireEmptyFolders(user.getUsername());
        String rel = relOf(file, root);
        return rel == null ? "" : parentOf(rel);
    }

    public int deleteFolder(String userId, String key) {
        String k = cleanKey(key);
        if (k.isEmpty() || isArea(k)) {
            throw new IllegalArgumentException("Folder not found.");   // never delete "everything"
        }
        User user = userDAO.findById(userId);
        Path root = user == null ? null : rootOrNull(user.getUsername());
        if (root == null) throw new IllegalArgumentException("Folder not found.");
        int removed = 0;
        for (Entry e : entriesOf(user.getUsername(), root)) {
            if (restUnder(e.rel(), k) != null && deleteStored(e.file(), root)) {
                removed++;
            }
        }
        retireEmptyFolders(user.getUsername());
        return removed;
    }

    /**
     * Deletes a file: first the physical file, then its row is marked DELETED. The row keeps its filename,
     * uploader, IP address, size and upload timestamp, so Upload history can still list it. If the file
     * cannot be removed from disk the row stays UPLOADED and false is returned.
     * A share of a folder that merely pointed at this file is first moved to another file in that folder.
     */
    private boolean deleteStored(FileUpload file, Path root) {
        if (!removeFromDisk(file, root)) return false;
        shareDAO.reanchorFolderShares(file.getUploadTimestamp());
        return fileDAO.markDeleted(file.getUploadedBy(), file.getUploadTimestamp()) == 1;
    }

    /** True when the file is gone from disk (removed now, or already missing); false if removing it failed. */
    private boolean removeFromDisk(FileUpload file, Path root) {
        try {
            Path path = Paths.get(file.getFilename()).toAbsolutePath().normalize();
            if (!path.startsWith(root)) return true;      // not ours to touch: nothing to remove
            Files.deleteIfExists(path);
            removeEmptyParents(path.getParent(), root);
            return true;
        } catch (IOException | InvalidPathException e) {
            log.warn("Could not remove file from disk: {}", file.getFilename(), e);
            return false;
        }
    }

    /** Removes empty folders left behind, but never the account folder or its in / out / auto. */
    private void removeEmptyParents(Path dir, Path root) throws IOException {
        Set<Path> keep = new HashSet<>();
        keep.add(root);
        keep.add(root.resolve(inDirName));
        keep.add(root.resolve(outDirName));
        keep.add(root.resolve(autoDirName));
        while (dir != null && dir.startsWith(root) && !keep.contains(dir)) {
            try {
                Files.delete(dir);          // only succeeds when empty
            } catch (IOException e) {
                break;
            }
            dir = dir.getParent();
        }
    }

    /* ----------------------------------------------------------- browsing view */

    /** Walks up to the nearest folder that still exists; "" means the top level. */
    public String nearestExistingPath(String userId, String path) {
        String key = cleanKey(path);
        if (key.isEmpty()) return "";
        if (firstSegment(key).equals(autoDirName) && !isAdmin(userId)) return "";     // auto belongs to admins
        User user = userDAO.findById(userId);
        Path root = user == null ? null : rootOrNull(user.getUsername());
        if (root == null) return "";
        List<Entry> entries = entriesOf(user.getUsername(), root);
        while (!key.isEmpty() && !isArea(key) && !hasFilesUnder(entries, key)) {
            key = parentOf(key);
        }
        return key;
    }

    private static boolean hasFilesUnder(List<Entry> entries, String folderKey) {
        return entries.stream().anyMatch(e -> restUnder(e.rel(), folderKey) != null);
    }

    public DriveView getView(String userId, String key) {
        User user = userDAO.findById(userId);
        Path root = user == null ? null : rootOrNull(user.getUsername());
        List<Entry> entries = root == null ? List.of() : entriesOf(user.getUsername(), root);
        String here = cleanKey(key);

        
        int inCount = 0;
        int outCount = 0;
        int autoCount = 0;
        Map<String, List<Entry>> subfolders = new LinkedHashMap<>();
        List<DriveItem> files = new ArrayList<>();
        for (Entry e : entries) {
            if (here.isEmpty() && e.rel().contains("/")) {          // count what is inside in / out / auto
                String first = firstSegment(e.rel());
                if (first.equals(inDirName)) inCount++;
                else if (first.equals(outDirName)) outCount++;
                else if (first.equals(autoDirName)) autoCount++;
            }
            String rest = restUnder(e.rel(), here);
            if (rest == null) continue;
            int slash = rest.indexOf('/');
            if (slash < 0) {
                files.add(fileItem(e));
            } else {
                String child = rest.substring(0, slash);
                if (here.isEmpty() && isArea(child)) continue;      // shown as the fixed folders below
                subfolders.computeIfAbsent(child, c -> new ArrayList<>()).add(e);
            }
        }

        List<DriveItem> pinned = new ArrayList<>();                 // in, out and auto stay first on the top level
        if (here.isEmpty()) {
            pinned.add(systemFolder(inDirName, inCount));
            pinned.add(systemFolder(outDirName, outCount));
            if (isAdmin(userId)) pinned.add(systemFolder(autoDirName, autoCount));
        }
        List<DriveItem> rest = new ArrayList<>(files);
        subfolders.forEach((child, list) -> rest.add(folderItem(child, join(here, child), list)));
        rest.sort(Comparator
                .comparing(DriveItem::getUploadTime, Comparator.nullsLast(Comparator.reverseOrder()))
                .thenComparing(DriveItem::getName, String.CASE_INSENSITIVE_ORDER));

        List<DriveItem> items = new ArrayList<>(pinned);
        items.addAll(rest);
        return new DriveView(items, here);
    }

    /**
     * The places where something was added most recently, newest first: in, out or auto when a file was
     * uploaded or shared into them, and files or folders uploaded at the top level. Each one is shown as it is:
     * a folder (with everything in it) or a single file.
     */
    public List<DriveItem> getRecent(String userId, int limit) {
        User user = userDAO.findById(userId);
        Path root = user == null ? null : rootOrNull(user.getUsername());
        List<Entry> entries = root == null ? List.of() : entriesOf(user.getUsername(), root);   // newest first

        Map<String, List<Entry>> groups = new LinkedHashMap<>();
        for (Entry e : entries) {
            String first = firstSegment(e.rel());
            boolean inside = e.rel().contains("/");
            String group = !inside ? "file:" + Stamp.text(e.file().getUploadTimestamp())
                    : isArea(first) ? "area:" + first : "folder:" + first;
            groups.computeIfAbsent(group, g -> new ArrayList<>()).add(e);      // first seen = newest member
        }

        List<DriveItem> recent = new ArrayList<>();
        for (Map.Entry<String, List<Entry>> group : groups.entrySet()) {
            if (recent.size() >= limit) break;
            List<Entry> list = group.getValue();
            Entry newest = list.get(0);
            String kind = group.getKey().substring(0, group.getKey().indexOf(':'));
            String name = group.getKey().substring(group.getKey().indexOf(':') + 1);
            DriveItem item;
            if (kind.equals("file")) {
                item = fileItem(newest);
            } else {
                item = folderItem(name, name, list);                           // opens in / out / auto, or the folder
                item.setSystem(kind.equals("area"));
                item.setLatestName(fileNameOf(newest.file().getFilename()));
            }
            recent.add(item);
        }
        return recent;
    }

    public List<DriveItem> getUploadHistory(String userId) {
        List<DriveItem> items = new ArrayList<>(getView(userId, inDirName).getItems());
        items.sort(Comparator.comparing(DriveItem::getUploadTime,
                Comparator.nullsLast(Comparator.reverseOrder())));
        return items;
    }

    private static DriveItem systemFolder(String name, int fileCount) {
        DriveItem item = new DriveItem();
        item.setSystem(true);
        item.setFolder(true);
        item.setName(name);
        item.setPath(name);
        item.setFileCount(fileCount);
        item.setSizeText("-");
        item.setTypeText("Folder");
        item.setUploadedText("-");
        item.setIpAddress("-");
        return item;
    }

    private static DriveItem fileItem(Entry e) {
        FileUpload f = e.file();
        String name = fileNameOf(f.getFilename());
        int dot = name.lastIndexOf('.');
        DriveItem item = new DriveItem();
        item.setFolder(false);
        item.setUploadId(Stamp.text(f.getUploadTimestamp()));
        item.setName(name);
        item.setSizeText(humanSize(f.getFileSize()));
        item.setTypeText(dot > 0 && dot < name.length() - 1 ? name.substring(dot + 1).toUpperCase(Locale.ROOT) + " file" : "File");
        item.setUploadTime(f.getUploadTime());
        item.setUploadedText(whenText(f.getUploadTime()));
        item.setIpAddress(ipText(f.getIpAddress()));
        return item;
    }

    private static String ipText(String ip) {
        return ip == null || ip.isBlank() ? "-" : ip;
    }

    private static DriveItem folderItem(String name, String key, List<Entry> entries) {
        long total = 0;
        LocalDateTime latest = null;
        for (Entry e : entries) {
            total += e.file().getFileSize();
            LocalDateTime time = e.file().getUploadTime();
            if (time != null && (latest == null || time.isAfter(latest))) latest = time;
        }
        DriveItem item = new DriveItem();
        item.setFolder(true);
        item.setName(name);
        item.setPath(key);
        item.setFileCount(entries.size());
        item.setSizeText(humanSize(total));
        item.setTypeText("Folder");
        item.setUploadTime(latest);
        item.setUploadedText(whenText(latest));
        item.setIpAddress(ipText(entries.get(0).file().getIpAddress()));
        return item;
    }

    /* ----------------------------------------------------------------- helpers */

    public static String parentOf(String path) {
        if (path == null) return "";
        int i = path.lastIndexOf('/');
        return i < 0 ? "" : path.substring(0, i);
    }

    /** The name a person gave a file: the last part of its full path, without the timestamp prefix. */
    public static String fileNameOf(String fullPath) {
        return Stamp.displayName(fullPath.substring(fullPath.lastIndexOf('/') + 1));
    }

    /** The name of a folder, from its full path. */
    public static String folderNameOf(String fullPath) {
        return fullPath.substring(fullPath.lastIndexOf('/') + 1);
    }

    /** What is left of a path below a folder ("" key = everything), or null if it is not below it. */
    private static String restUnder(String rel, String folderKey) {
        if (folderKey.isEmpty()) return rel;
        return rel.startsWith(folderKey + "/") ? rel.substring(folderKey.length() + 1) : null;
    }

    private static String firstSegment(String path) {
        int i = path.indexOf('/');
        return i < 0 ? path : path.substring(0, i);
    }

    private boolean isArea(String name) {
        return name.equals(inDirName) || name.equals(outDirName) || name.equals(autoDirName);
    }

    /** Every file of one person, newest first, with its path below the account folder. */
    private List<Entry> entriesOf(String username, Path root) {
        List<Entry> entries = new ArrayList<>();
        for (FileUpload f : fileDAO.findByUploadedBy(username)) {
            String rel = relOf(f, root);
            if (rel != null) entries.add(new Entry(f, rel));
        }
        return entries;
    }

    private static String relOf(FileUpload f, Path root) {
        try {
            Path path = Paths.get(f.getFilename()).toAbsolutePath().normalize();
            return path.startsWith(root) && !path.equals(root) ? slashed(root.relativize(path)) : null;
        } catch (InvalidPathException e) {
            return null;
        }
    }

    /** A browsing key: "" or a safe path with "/" between parts. Throws IllegalArgumentException if it is not. */
    private static String cleanKey(String key) {
        if (key == null || key.isBlank()) return "";
        return safePath(key.replace('\\', '/'));
    }

    private static String join(String... parts) {
        return Stream.of(parts).filter(s -> s != null && !s.isBlank()).collect(Collectors.joining("/"));
    }

    private static String cleanDirName(String value, String fallback) {
        String v = value == null ? "" : value.trim().replace('\\', '/');
        while (v.startsWith("/")) v = v.substring(1);
        while (v.endsWith("/")) v = v.substring(0, v.length() - 1);
        return v.isEmpty() || v.contains("/") || v.equals(".") || v.equals("..") ? fallback : v;
    }

    /** Paths are saved in the database with "/" on every system. */
    private static String slashed(Path path) {
        return path.toString().replace('\\', '/');
    }

    /* ----------------------------------------------------- folders on disk */

    private String usernameOf(String userId) throws IOException {
        User user = userDAO.findById(userId);
        if (user == null) throw new IOException("Unknown account");
        return user.getUsername();
    }

    /** For callers that cannot throw IOException: the account must exist (the controllers have checked it). */
    private String usernameFor(String userId) {
        try {
            return usernameOf(userId);
        } catch (IOException e) {
            throw new IllegalArgumentException("Unknown account");
        }
    }

    private Path userRootFor(String userId) {
        try {
            return userRoot(usernameOf(userId));
        } catch (IOException e) {
            throw new IllegalArgumentException("Invalid storage location");
        }
    }

    /** uploads/username, never outside the storage root. */
    private Path userRoot(String username) throws IOException {
        if (!isSafeUsername(username)) throw new IOException("Invalid storage location");
        Path dir = storageRoot.resolve(username).normalize();
        if (!dir.startsWith(storageRoot) || dir.equals(storageRoot)) throw new IOException("Invalid storage location");
        return dir;
    }

    private Path rootOrNull(String username) {
        try {
            return userRoot(username);
        } catch (IOException | RuntimeException e) {
            return null;
        }
    }

    /** Where a file is on disk: the saved path, which must lie inside its owner's folder. Null if it is not there. */
    private Path locate(FileUpload file) throws IOException {
        Path root = userRoot(file.getUploadedBy());
        try {
            Path path = Paths.get(file.getFilename()).toAbsolutePath().normalize();
            if (path.startsWith(root) && Files.isRegularFile(path)) return path;
        } catch (InvalidPathException e) {
            // falls through to the warning
        }
        log.warn("File not found on disk: {} ({})", file.getFilename(), Stamp.text(file.getUploadTimestamp()));
        return null;
    }

    private static boolean isUnnamed(MultipartFile file) {
        return file == null || file.getOriginalFilename() == null || file.getOriginalFilename().isBlank();
    }

    /** Rejects absolute paths, drive letters, empty / "." / ".." segments and control characters. */
    private static String safePath(String raw) {
        String path = raw.replace('\\', '/');
        if (path.startsWith("/") || path.matches("^[A-Za-z]:.*")) {
            throw new IllegalArgumentException("Invalid file path.");
        }
        for (String part : path.split("/", -1)) {
            if (part.isEmpty() || part.equals(".") || part.equals("..")) {
                throw new IllegalArgumentException("Invalid file path.");
            }
            checkName(part);
        }
        return path;
    }

    /**
     * Applies the account's own rules (users table): minimum and maximum size, blocked extensions and,
     * when the list is not empty, the only extensions allowed. Blocked wins over allowed.
     * The message starts with the problem, without the file name: callers add the name where needed.
     */
    private static void enforceLimits(User user, String fileName, long size) {
        if (user == null) return;
        if (size < user.getMinSize()) {
            throw new IllegalArgumentException("File is too small (minimum " + humanSize(user.getMinSize()) + ").");
        }
        if (size > user.getMaxSize()) {
            throw new IllegalArgumentException("File is too large (maximum " + humanSize(user.getMaxSize()) + ").");
        }
        int dot = fileName.lastIndexOf('.');
        String ext = dot > 0 ? fileName.substring(dot + 1).toLowerCase(Locale.ROOT) : "";

        Set<String> blocked = parseExtensions(user.getBlockedExtensions());
        if (!ext.isEmpty() && blocked.contains(ext)) {
            throw new IllegalArgumentException("." + ext + " files are not allowed.");
        }
        Set<String> allowed = parseExtensions(user.getAllowedExtensions());
        if (!allowed.isEmpty() && !allowed.contains(ext)) {
            String list = allowed.stream().map(e -> "." + e).collect(Collectors.joining(", "));
            throw new IllegalArgumentException("Only " + list + " files are allowed.");
        }
    }

    /** "PDF, .png;jpg" becomes {jpg, pdf, png}: lower case, no dots, no blanks. */
    private static Set<String> parseExtensions(String list) {
        Set<String> result = new TreeSet<>();
        if (list == null) return result;
        for (String part : list.split("[,;\\s]+")) {
            String ext = part.trim().toLowerCase(Locale.ROOT);
            while (ext.startsWith(".")) ext = ext.substring(1);
            if (!ext.isEmpty()) result.add(ext);
        }
        return result;
    }

    private static String checkName(String name) {
        if (name == null || name.isBlank() || name.length() > MAX_NAME_LENGTH
                || name.equals(".") || name.equals("..")
                || name.chars().anyMatch(c -> c < 32)) {
            throw new IllegalArgumentException("Invalid file name.");
        }
        return name;
    }

    /** Two files with the same name in one folder must not clash inside the zip. */
    private static String uniqueEntry(Set<String> used, String name) {
        if (used.add(name)) return name;
        int slash = name.lastIndexOf('/') + 1;
        int dot = name.lastIndexOf('.');
        String stem = dot > slash ? name.substring(0, dot) : name;
        String ext = dot > slash ? name.substring(dot) : "";
        for (int i = 2; ; i++) {
            String candidate = stem + " (" + i + ")" + ext;
            if (used.add(candidate)) return candidate;
        }
    }

    private static String abbreviate(String value, int max) {
        if (value == null) return null;
        return value.length() <= max ? value : value.substring(0, max);
    }

    public static String whenText(LocalDateTime time) {
        return time == null ? "-" : WHEN.format(time);
    }

    public static String humanSize(long bytes) {
        if (bytes < 1024) return bytes + " B";
        String[] units = {"KB", "MB", "GB", "TB"};
        double value = bytes;
        int unit = -1;
        do {
            value /= 1024;
            unit++;
        } while (value >= 1024 && unit < units.length - 1);
        return String.format(Locale.ROOT, "%.1f %s", value, units[unit]);
    }
}