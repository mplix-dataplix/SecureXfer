package com.example.my_drive.service;

import com.example.my_drive.dao.FileDAO;
import com.example.my_drive.dao.UserDAO;
import com.example.my_drive.model.Crumb;
import com.example.my_drive.model.DriveItem;
import com.example.my_drive.model.DriveView;
import com.example.my_drive.model.FileUpload;
import com.example.my_drive.model.Role;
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
import java.nio.file.DirectoryNotEmptyException;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/**
 * Files live on disk as   uploads/&lt;username&gt;/in | out | auto.
 *
 * Browsing keys (the ?path= of the drive page):
 *   ""                  the top level: the folders in, out, auto, plus whatever is uploaded right here
 *   "&lt;id&gt;/sub"         a folder uploaded at the top level (saved in uploads/&lt;username&gt;/ next to in, out, auto)
 *   "in" / "auto"       the top of that folder
 *   "in/&lt;id&gt;/sub/dir"  a folder inside it   (&lt;id&gt; is the uploaded folder's id, as before)
 *   "out"               the top of out: what other people shared with you (copied there), plus your own uploads
 *
 * Folder keys without a leading "in/", "out/" or "auto/" belong to the top level (the shares table stores them that way).
 */
@Service
public class FileService {

    private static final Logger log = LoggerFactory.getLogger(FileService.class);

    public static final String AREA_IN = "in";
    public static final String AREA_OUT = "out";
    public static final String AREA_AUTO = "auto";
    /** The top level of the account folder, next to in / out / auto. Its browsing key is "". */
    public static final String AREA_ROOT = "";

    private static final int MAX_NAME_LENGTH = 255;
    private static final int MAX_DIRECTORY_LENGTH = 500;
    private static final String DEFAULT_FOLDER_NAME = "Uploaded folder";
    private static final DateTimeFormatter WHEN =
            DateTimeFormatter.ofPattern("dd MMM yyyy, HH:mm", Locale.ENGLISH);

    /** Names Windows refuses for a folder, with or without an extension. */
    private static final Set<String> RESERVED_NAMES = Set.of(
            "con", "prn", "aux", "nul",
            "com1", "com2", "com3", "com4", "com5", "com6", "com7", "com8", "com9",
            "lpt1", "lpt2", "lpt3", "lpt4", "lpt5", "lpt6", "lpt7", "lpt8", "lpt9");

    public record Download(Resource resource, String fileName, String contentType) { }

    public record FolderZip(String zipName, String prefix, List<FileUpload> files) { }

    private record Pending(MultipartFile file, String fileName, String relativeDirectory) { }

    /** A place in the drive: area ("in" or "auto"), then optionally an uploaded folder and a path inside it. */
    private record Location(String area, String folderId, String sub) { }

    private record Target(String area, String folderId, String directory) { }

    private final FileDAO fileDAO;
    private final UserDAO userDAO;
    private final Path storageRoot;
    private final String inDirName;
    private final String outDirName;
    private final String autoDirName;

    /** One-off clean-up, off by default: set app.cleanup.below-min-size=true, start once, then turn it off. */
    @Value("${app.cleanup.below-min-size:false}")
    private boolean cleanupBelowMinSize;

    public FileService(FileDAO fileDAO, UserDAO userDAO,
                       @Value("${file.storage.location:uploads}") String storageLocation,
                       @Value("${file.upload-indir:in}") String inDir,
                       @Value("${file.upload-outdir:out}") String outDir,
                       @Value("${file.upload-autodir:auto}") String autoDir) {
        this.fileDAO = fileDAO;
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

    /** Renames uploads/oldName to uploads/newName and fixes the saved paths. Returns an error message, or null. */
    public String renameUserStorage(String userId, String oldName, String newName) {
        if (!isSafeUsername(newName)) return "That username can't be used. Choose another.";
        try {
            Path from = userRoot(oldName);
            Path to = userRoot(newName);
            if (Files.exists(to)) return "That username can't be used right now: its storage folder already exists.";
            if (Files.exists(from)) {
                Files.move(from, to);
                fileDAO.rewritePathPrefix(userId, from.toString(), to.toString());
            }
            ensureUserFolders(newName, roleOf(userId));
            return null;
        } catch (IOException | RuntimeException e) {
            log.error("Could not rename the storage folder {} to {}", oldName, newName, e);
            return "Could not rename the storage folder. Please try again.";
        }
    }

    /** Removes everything a user stored on disk. Best effort: a problem is logged, not thrown. */
    public void deleteUserStorage(String userId, String username) {
        try {
            deleteTree(userRoot(username));
        } catch (IOException | RuntimeException e) {
            log.warn("Could not remove the storage of {}", username, e);
        }
        try {
            Path legacy = storageRoot.resolve(userId).normalize();     // the old uploads/<uuid> layout
            if (legacy.startsWith(storageRoot) && !legacy.equals(storageRoot)) deleteTree(legacy);
        } catch (IOException | RuntimeException e) {
            log.warn("Could not remove the old storage of user {}", userId, e);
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

    /**
     * On start-up: gives every account its folders (auto for admins only), saves their paths, and moves files saved by the
     * older layout (uploads/&lt;user-uuid&gt;/...) into uploads/&lt;username&gt;/in. Safe to run again.
     */
    @EventListener(ApplicationReadyEvent.class)
    @Order(Ordered.HIGHEST_PRECEDENCE)      // before ShareQueue picks up waiting shares
    public void prepareStorage() {
        for (String[] account : userDAO.findAllIdAndUsername()) {
            try {
                migrateLegacyStorage(account[0], account[1]);
                syncUserFolders(account[0]);
            } catch (IOException | RuntimeException e) {
                log.warn("Could not prepare the storage of {}", account[1], e);
            }
        }
        if (cleanupBelowMinSize) removeFilesBelowMinSize();
    }

    /**
     * Deletes every file smaller than its owner's minimum size (users.min_size, 1 KB by default):
     * the database row, the file on disk, and any share of that file (ON DELETE CASCADE).
     */
    private void removeFilesBelowMinSize() {
        int removed = 0;
        for (String[] account : userDAO.findAllIdAndUsername()) {
            User user = userDAO.findById(account[0]);
            if (user == null) continue;
            for (FileUpload file : fileDAO.findSmallerThan(user.getUserId(), user.getMinSize())) {
                if (fileDAO.deleteByUploadIdAndUserId(file.getUploadId(), user.getUserId()) == 1) {
                    removeFromDisk(file, user.getUserId());
                    log.info("Deleted {} ({} bytes) of {}: below the minimum size of {} bytes",
                            file.getFileName(), file.getFileSize(), user.getUsername(), user.getMinSize());
                    removed++;
                }
            }
        }
        log.info("Clean-up finished: {} file(s) below the minimum size deleted", removed);
    }

    private void migrateLegacyStorage(String userId, String username) throws IOException {
        Path legacy = storageRoot.resolve(userId).normalize();
        if (!legacy.startsWith(storageRoot) || legacy.equals(storageRoot) || !Files.isDirectory(legacy)) return;
        Path in = userRoot(username).resolve(inDirName);
        Files.createDirectories(in);
        mergeMove(legacy, in);
        int rows = fileDAO.rewritePathPrefix(userId, legacy.toString(), in.toString());
        log.info("Moved the files of {} into {} ({} records updated)", username, in, rows);
    }

    /** Moves the contents of one folder into another, merging folders and never overwriting a file. */
    private void mergeMove(Path from, Path to) throws IOException {
        List<Path> children;
        try (Stream<Path> list = Files.list(from)) {
            children = list.toList();
        }
        for (Path child : children) {
            Path target = to.resolve(child.getFileName().toString());
            if (Files.isDirectory(child) && Files.isDirectory(target)) {
                mergeMove(child, target);
            } else if (Files.exists(target)) {
                log.warn("Not moving {}: {} already exists", child, target);
            } else {
                Files.move(child, target);
            }
        }
        try {
            Files.deleteIfExists(from);
        } catch (DirectoryNotEmptyException e) {
            // something could not be moved; leave the old folder alone
        }
    }

    /* ------------------------------------------------------------ sharing = copying */

    /**
     * Copies a shared file or folder from the owner's drive into the recipient's out folder, as the
     * recipient's own files (they can open, download, share and delete them like any other).
     * Nothing is left half-done: if one file fails, the copies made so far are removed again.
     */
    public void copyToOut(String ownerId, String recipientId, Long uploadId, String folderKey) throws IOException {
        Path ownerRoot = userRoot(usernameOf(ownerId));
        Path outDir = areaDirectory(recipientId, AREA_OUT);
        List<Path> made = new ArrayList<>();
        try {
            if (uploadId != null) {
                FileUpload source = fileDAO.findByUploadIdAndUserId(uploadId, ownerId);
                if (source == null) throw new IOException("File not found");
                copyOne(source, ownerRoot, outDir, recipientId, null, "", made);
            } else {
                FolderZip zip = prepareFolderZip(ownerId, folderKey);
                String newFolderId = UUID.randomUUID().toString();
                for (FileUpload source : zip.files()) {
                    String relative = relativePathOf(source);
                    String rest = relative.length() > zip.prefix().length() ? relative.substring(zip.prefix().length()) : "";
                    if (rest.startsWith("/")) rest = rest.substring(1);
                    copyOne(source, ownerRoot, outDir, recipientId, newFolderId,
                            rest.isEmpty() ? zip.zipName() : zip.zipName() + "/" + rest, made);
                }
            }
        } catch (IOException | RuntimeException e) {
            for (Path copy : made) {
                try {
                    Files.deleteIfExists(copy);
                    removeEmptyParents(copy.getParent(), recipientId);
                } catch (IOException ignored) {
                    // best effort
                }
                fileDAO.deleteByUserIdAndFilePath(recipientId, copy.toString());
            }
            throw e;
        }
    }

    private void copyOne(FileUpload source, Path ownerRoot, Path outDir, String recipientId,
                         String folderId, String relativeDirectory, List<Path> made) throws IOException {
        Path from = locate(source, ownerRoot);
        if (from == null) throw new IOException("File is missing on disk");

        Path directory = relativeDirectory.isEmpty() ? outDir : outDir.resolve(relativeDirectory).normalize();
        if (!directory.startsWith(outDir)) throw new IOException("Invalid destination directory");
        Files.createDirectories(directory);

        String storedName = UUID.randomUUID() + extensionOf(source.getFileName());
        Path destination = directory.resolve(storedName).normalize();
        if (!destination.startsWith(outDir)) throw new IOException("Invalid file destination");
        Files.copy(from, destination);
        made.add(destination);

        FileUpload row = new FileUpload();
        row.setUserId(recipientId);
        row.setFolderId(folderId);
        row.setFileName(source.getFileName());
        row.setStoredFileName(storedName);
        row.setFilePath(destination.toString());
        row.setRelativePath(relativeDirectory);
        row.setFileSize(source.getFileSize());
        row.setFileType(source.getFileType());
        row.setIpAddress(null);                 // the sender's address is not passed on
        if (fileDAO.save(row) != 1) throw new IOException("File information could not be saved");
    }

    /* ------------------------------------------------------------------ upload */

    /** Loose files, into the open folder (parentKey) or the top of "in" (blank parentKey). */
    public int uploadFiles(List<MultipartFile> files, String userId, String ip, String parentKey)
            throws IOException {
        Target target = targetFor(userId, parentKey);
        List<Pending> pending = new ArrayList<>();
        if (files != null) {
            for (MultipartFile file : files) {
                if (isUnnamed(file)) continue;
                String name = file.getOriginalFilename().replace('\\', '/');
                name = name.substring(name.lastIndexOf('/') + 1);
                pending.add(new Pending(file, checkName(name), target.directory()));
            }
        }
        return storeAll(pending, userId, ip, target.area(), target.folderId());
    }

    /** A chosen folder: the browser sends each file with its path ("Folder/sub/file.txt"). */
    public int uploadFolder(List<MultipartFile> files, String userId, String ip, String parentKey)
            throws IOException {
        Target target = targetFor(userId, parentKey);
        String folderId = target.folderId() != null ? target.folderId() : UUID.randomUUID().toString();
        List<Pending> pending = new ArrayList<>();
        if (files != null) {
            for (MultipartFile file : files) {
                if (isUnnamed(file)) continue;
                String path = safePath(file.getOriginalFilename());
                int slash = path.lastIndexOf('/');
                String directory = join(target.directory(), slash < 0 ? "" : path.substring(0, slash));
                if (directory.length() > MAX_DIRECTORY_LENGTH) {
                    throw new IllegalArgumentException("Folder path is too long.");
                }
                pending.add(new Pending(file, checkName(path.substring(slash + 1)), directory));
            }
        }
        if (newTopLevelFolder(target)) {
            for (Pending p : pending) rejectReservedName(p.relativeDirectory());
        }
        return storeAll(pending, userId, ip, target.area(), folderId);
    }

    /** True when a folder would be created straight in the account folder (where in / out / auto live). */
    private static boolean newTopLevelFolder(Target target) {
        return AREA_ROOT.equals(target.area()) && target.folderId() == null;
    }

    private void rejectReservedName(String relativeDirectory) {
        if (relativeDirectory == null || relativeDirectory.isEmpty()) return;
        String first = relativeDirectory.split("/")[0];
        if (first.equalsIgnoreCase(inDirName) || first.equalsIgnoreCase(outDirName) || first.equalsIgnoreCase(autoDirName)) {
            throw new IllegalArgumentException("A folder here can't be called \"" + first + "\": in, out and auto are reserved.");
        }
    }

    private Target targetFor(String userId, String parentKey) {
        Location loc = parse(parentKey);
        if (loc == null) return new Target(AREA_ROOT, null, "");           // blank: the top level
        if (AREA_AUTO.equals(loc.area()) && !isAdmin(userId)) throw new IllegalArgumentException("Folder not found.");
        if (loc.folderId() == null) return new Target(loc.area(), null, "");
        List<FileUpload> existing = fileDAO.findByFolderIdAndUserId(loc.folderId(), userId);
        if (existing.isEmpty()) throw new IllegalArgumentException("Folder not found.");
        String area = areaOf(existing.get(0), userRootOrNull(userId));
        return new Target(area, loc.folderId(), join(rootName(existing.get(0)), loc.sub()));
    }

    private int storeAll(List<Pending> pending, String userId, String ip, String area, String folderId)
            throws IOException {
        if (pending.isEmpty()) throw new IllegalArgumentException("Select at least one file.");
        User owner = userDAO.findById(userId);
        for (Pending p : pending) {                       // check every file first, so nothing is half-saved
            try {
                enforceLimits(owner, p.fileName(), p.file().getSize());
            } catch (IllegalArgumentException e) {
                throw new IllegalArgumentException(p.fileName() + ": " + e.getMessage());
            }
        }
        Path areaDir = areaDirectory(userId, area);
        for (Pending p : pending) {
            store(p, areaDir, userId, ip, folderId);
        }
        return pending.size();
    }

    private void store(Pending p, Path userDir, String userId, String ip, String folderId) throws IOException {
        Path directory = p.relativeDirectory().isEmpty()
                ? userDir
                : userDir.resolve(p.relativeDirectory()).normalize();
        if (!directory.startsWith(userDir)) throw new IOException("Invalid destination directory");
        Files.createDirectories(directory);

        String storedName = UUID.randomUUID() + extensionOf(p.fileName());
        Path destination = directory.resolve(storedName).normalize();
        if (!destination.startsWith(userDir)) throw new IOException("Invalid file destination");

        try (InputStream in = p.file().getInputStream()) {
            Files.copy(in, destination);
        }

        FileUpload row = new FileUpload();
        row.setUserId(userId);
        row.setFolderId(folderId);
        row.setFileName(p.fileName());
        row.setStoredFileName(storedName);
        row.setFilePath(destination.toString());
        row.setRelativePath(p.relativeDirectory());
        row.setFileSize(p.file().getSize());
        row.setFileType(abbreviate(p.file().getContentType(), 255));
        row.setIpAddress(abbreviate(ip, 45));

        try {
            if (fileDAO.save(row) != 1) throw new IOException("File information could not be saved");
        } catch (RuntimeException | IOException e) {
            Files.deleteIfExists(destination);   // never leave an orphan file on disk
            throw e;
        }
    }

    /* ---------------------------------------------------------------- download */

    public Download downloadFile(long uploadId, String userId) throws IOException {
        FileUpload file = fileDAO.findByUploadIdAndUserId(uploadId, userId);
        if (file == null) throw new IOException("File not found");
        Path path = locate(file, userId);
        if (path == null) throw new IOException("File is missing on disk");
        return new Download(new UrlResource(path.toUri()), file.getFileName(), file.getFileType());
    }

    public FolderZip prepareFolderZip(String userId, String path) throws IOException {
        Location loc = parse(path);
        if (loc == null || loc.folderId() == null) throw new IllegalArgumentException("Folder not found.");
        List<FileUpload> files = filesUnder(loc, userId);
        if (files.isEmpty()) throw new IOException("Folder not found");

        String prefix = join(rootName(files.get(0)), loc.sub());
        String name = prefix.isEmpty() ? "folder" : prefix.substring(prefix.lastIndexOf('/') + 1);
        return new FolderZip(name, prefix, files);
    }

    /** Streams the zip straight to the output, so big folders never sit in memory. */
    public void writeZip(FolderZip zip, String userId, OutputStream out) throws IOException {
        Path root = userRoot(usernameOf(userId));
        int strip = zip.prefix().lastIndexOf('/') + 1;
        Set<String> used = new HashSet<>();
        try (ZipOutputStream zos = new ZipOutputStream(out)) {
            for (FileUpload f : zip.files()) {
                Path source = locate(f, root);
                if (source == null) continue;
                String dir = relativePathOf(f).substring(strip);
                String entry = uniqueEntry(used, dir.isEmpty() ? f.getFileName() : dir + "/" + f.getFileName());
                zos.putNextEntry(new ZipEntry(entry));
                Files.copy(source, zos);
                zos.closeEntry();
            }
        }
    }

    /* ------------------------------------------------------------------ delete */

    /** Returns the location the file was in (to go back to), or null if it was not found. */
    public String deleteFile(long uploadId, String userId) {
        FileUpload file = fileDAO.findByUploadIdAndUserId(uploadId, userId);
        if (file == null || fileDAO.deleteByUploadIdAndUserId(uploadId, userId) != 1) return null;
        removeFromDisk(file, userId);
        return locationOf(file, userRootOrNull(userId));
    }

    public int deleteFolder(String userId, String path) {
        Location loc = parse(path);
        if (loc == null || loc.folderId() == null) {
            throw new IllegalArgumentException("Folder not found.");   // never delete "everything"
        }
        int removed = 0;
        for (FileUpload f : filesUnder(loc, userId)) {
            if (fileDAO.deleteByUploadIdAndUserId(f.getUploadId(), userId) == 1) {
                removeFromDisk(f, userId);
                removed++;
            }
        }
        return removed;
    }

    private void removeFromDisk(FileUpload file, String userId) {
        try {
            Path path = locate(file, userId);
            if (path == null) return;           // nothing on disk to remove
            Files.deleteIfExists(path);
            removeEmptyParents(path.getParent(), userId);
        } catch (IOException e) {
            log.warn("Could not remove file from disk: {}", file.getStoredFileName(), e);
        }
    }

    /** Removes empty folders left behind, but never the account folder or its in / out / auto. */
    private void removeEmptyParents(Path dir, String userId) throws IOException {
        Path root = userRoot(usernameOf(userId));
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
        Location loc = parse(path);
        if (loc == null) return "";
        if (AREA_AUTO.equals(loc.area()) && !isAdmin(userId)) return "";     // auto belongs to admins
        if (loc.folderId() == null) return loc.area();
        List<FileUpload> all = fileDAO.findByFolderIdAndUserId(loc.folderId(), userId);
        if (all.isEmpty()) return loc.area();
        String area = areaOf(all.get(0), userRootOrNull(userId));
        String sub = loc.sub();
        while (!sub.isEmpty() && !hasFilesUnder(all, sub)) {
            sub = parentOf(sub);
        }
        return keyOf(area, loc.folderId(), sub);
    }

    public DriveView getView(String userId, String path) {
        Location loc = parse(path);
        Path root = userRootOrNull(userId);
        List<Crumb> crumbs = new ArrayList<>();
        crumbs.add(new Crumb("My files", ""));

        List<DriveItem> pinned = new ArrayList<>();     // in, out and auto stay first on the top level
        List<DriveItem> folders = new ArrayList<>();
        List<DriveItem> files = new ArrayList<>();

        if (loc == null || loc.folderId() == null) {    // the top level, or the top of in / out / auto
            String area = loc == null ? AREA_ROOT : loc.area();
            if (loc != null) crumbs.add(new Crumb(area, area));
            int inCount = 0;
            int outCount = 0;
            int autoCount = 0;
            Map<String, List<FileUpload>> grouped = new LinkedHashMap<>();
            for (FileUpload f : fileDAO.findByUserId(userId)) {
                String fileArea = areaOf(f, root);
                switch (fileArea) {
                    case AREA_IN -> inCount++;
                    case AREA_OUT -> outCount++;
                    case AREA_AUTO -> autoCount++;
                    default -> { }
                }
                if (!area.equals(fileArea)) continue;
                if (f.getFolderId() == null) {
                    files.add(fileItem(f));
                } else {
                    grouped.computeIfAbsent(f.getFolderId(), id -> new ArrayList<>()).add(f);
                }
            }
            grouped.forEach((id, list) -> folders.add(folderItem(folderNameOf(list.get(0)), keyOf(area, id, ""), list)));
            if (loc == null) {
                pinned.add(systemFolder(AREA_IN, inCount));
                pinned.add(systemFolder(AREA_OUT, outCount));
                if (isAdmin(userId)) pinned.add(systemFolder(AREA_AUTO, autoCount));
            }
        } else {
            List<FileUpload> all = fileDAO.findByFolderIdAndUserId(loc.folderId(), userId);
            if (!all.isEmpty()) {
                String area = areaOf(all.get(0), root);
                if (!area.isEmpty()) crumbs.add(new Crumb(area, area));
                crumbs.add(new Crumb(folderNameOf(all.get(0)), keyOf(area, loc.folderId(), "")));
                StringBuilder walked = new StringBuilder();
                for (String segment : loc.sub().isEmpty() ? new String[0] : loc.sub().split("/")) {
                    if (walked.length() > 0) walked.append('/');
                    walked.append(segment);
                    crumbs.add(new Crumb(segment, keyOf(area, loc.folderId(), walked.toString())));
                }

                Map<String, List<FileUpload>> children = new LinkedHashMap<>();
                for (FileUpload f : all) {
                    if (!isUnder(f, loc.sub())) continue;
                    String inner = innerPath(relativePathOf(f));
                    String rest = loc.sub().isEmpty() ? inner
                            : inner.equals(loc.sub()) ? "" : inner.substring(loc.sub().length() + 1);
                    if (rest.isEmpty()) {
                        files.add(fileItem(f));
                    } else {
                        children.computeIfAbsent(rest.split("/")[0], c -> new ArrayList<>()).add(f);
                    }
                }
                children.forEach((child, list) ->
                        folders.add(folderItem(child, keyOf(area, loc.folderId(), join(loc.sub(), child)), list)));
            }
        }

        Comparator<DriveItem> newestFirst = Comparator
                .comparing(DriveItem::getUploadTime, Comparator.nullsLast(Comparator.reverseOrder()))
                .thenComparing(DriveItem::getName, String.CASE_INSENSITIVE_ORDER);
        List<DriveItem> rest = new ArrayList<>(folders);
        rest.addAll(files);
        rest.sort(newestFirst);
        List<DriveItem> items = new ArrayList<>(pinned);
        items.addAll(rest);
        return new DriveView(items, crumbs);
    }

    /**
     * The places where something was added most recently, newest first: in, out or auto when a file was
     * uploaded or shared into them, and files or folders uploaded at the top level. Each one is shown as it is:
     * a folder (with everything in it) or a single file.
     */
    public List<DriveItem> getRecent(String userId, int limit) {
        Path root = userRootOrNull(userId);
        Map<String, List<FileUpload>> entries = new LinkedHashMap<>();
        for (FileUpload f : fileDAO.findByUserId(userId)) {            // already newest first
            String area = areaOf(f, root);
            String key = !area.isEmpty() ? "area:" + area
                    : f.getFolderId() == null ? "file:" + f.getUploadId()
                    : "folder:" + f.getFolderId();
            entries.computeIfAbsent(key, k -> new ArrayList<>()).add(f);   // first seen = newest member
        }
        List<DriveItem> recent = new ArrayList<>();
        for (Map.Entry<String, List<FileUpload>> entry : entries.entrySet()) {
            if (recent.size() >= limit) break;
            List<FileUpload> group = entry.getValue();
            FileUpload newest = group.get(0);
            DriveItem item;
            if (entry.getKey().startsWith("area:")) {
                String area = entry.getKey().substring("area:".length());
                item = folderItem(area, area, group);                  // opens in / out / auto
                item.setSystem(true);
            } else if (newest.getFolderId() == null) {
                item = fileItem(newest);
            } else {
                item = folderItem(folderNameOf(newest), keyOf(AREA_ROOT, newest.getFolderId(), ""), group);
            }
            if (item.isFolder()) item.setLatestName(newest.getFileName());
            recent.add(item);
        }
        return recent;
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

    private DriveItem fileItem(FileUpload f) {
        DriveItem item = new DriveItem();
        item.setFolder(false);
        item.setUploadId(f.getUploadId());
        item.setName(f.getFileName());
        item.setSizeText(humanSize(f.getFileSize()));
        item.setTypeText(f.getFileType() == null || f.getFileType().isBlank() ? "File" : f.getFileType());
        item.setUploadTime(f.getUploadTime());
        item.setUploadedText(whenText(f.getUploadTime()));
        item.setIpAddress(ipText(f.getIpAddress()));
        return item;
    }

    private static String ipText(String ip) {
        return ip == null || ip.isBlank() ? "-" : ip;
    }

    private DriveItem folderItem(String name, String key, List<FileUpload> files) {
        long total = 0;
        LocalDateTime latest = null;
        for (FileUpload f : files) {
            total += f.getFileSize();
            if (f.getUploadTime() != null && (latest == null || f.getUploadTime().isAfter(latest))) {
                latest = f.getUploadTime();
            }
        }
        DriveItem item = new DriveItem();
        item.setFolder(true);
        item.setName(name);
        item.setPath(key);
        item.setFileCount(files.size());
        item.setSizeText(humanSize(total));
        item.setTypeText("Folder");
        item.setUploadTime(latest);
        item.setUploadedText(whenText(latest));
        item.setIpAddress(ipText(files.get(0).getIpAddress()));
        return item;
    }

    /* ----------------------------------------------------------------- helpers */

    public static String parentOf(String path) {
        if (path == null) return "";
        int i = path.lastIndexOf('/');
        return i < 0 ? "" : path.substring(0, i);
    }

    /**
     * Parses a browsing key. Blank = the top level (null). "in" / "out" / "auto" = the top of that folder.
     * "in/id/sub", "out/id/sub", "auto/id/sub" or the older "id/sub" = a folder inside it.
     */
    private static Location parse(String path) {
        if (path == null || path.isBlank()) return null;
        String p = path.replace('\\', '/');
        String area = AREA_ROOT;
        int slash = p.indexOf('/');
        String first = slash < 0 ? p : p.substring(0, slash);
        if (first.equals(AREA_IN) || first.equals(AREA_OUT) || first.equals(AREA_AUTO)) {
            area = first;
            p = slash < 0 ? "" : p.substring(slash + 1);
            if (p.isEmpty()) return new Location(area, null, "");
            slash = p.indexOf('/');
        }
        String id = slash < 0 ? p : p.substring(0, slash);
        String sub = slash < 0 ? "" : p.substring(slash + 1);
        try {
            id = UUID.fromString(id).toString();
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException("Folder not found.");
        }
        if (!sub.isEmpty()) sub = safePath(sub);
        return new Location(area, id, sub);
    }

    private List<FileUpload> filesUnder(Location loc, String userId) {
        return fileDAO.findByFolderIdAndUserId(loc.folderId(), userId).stream()
                .filter(f -> isUnder(f, loc.sub()))
                .toList();
    }

    private static boolean hasFilesUnder(List<FileUpload> all, String sub) {
        return all.stream().anyMatch(f -> isUnder(f, sub));
    }

    private static boolean isUnder(FileUpload f, String sub) {
        if (sub.isEmpty()) return true;
        String inner = innerPath(relativePathOf(f));
        return inner.equals(sub) || inner.startsWith(sub + "/");
    }

    private String locationOf(FileUpload f, Path root) {
        String area = areaOf(f, root);
        return f.getFolderId() == null ? area : keyOf(area, f.getFolderId(), innerPath(relativePathOf(f)));
    }

    /** The key without an area ("id" or "id/sub"): what the shares table stores. */
    private static String keyOf(String folderId, String sub) {
        return sub.isEmpty() ? folderId : folderId + "/" + sub;
    }

    /** The key used in the drive page's address: "in/id/sub", or "id/sub" for a folder at the top level. */
    private static String keyOf(String area, String folderId, String sub) {
        return area.isEmpty() ? keyOf(folderId, sub) : area + "/" + keyOf(folderId, sub);
    }

    private static String join(String... parts) {
        return Stream.of(parts).filter(s -> s != null && !s.isBlank()).collect(java.util.stream.Collectors.joining("/"));
    }

    private static String relativePathOf(FileUpload f) {
        return f.getRelativePath() == null ? "" : f.getRelativePath().replace('\\', '/');
    }

    /** First path segment of the relative path = the uploaded root folder's name ("" if none). */
    private static String rootName(FileUpload f) {
        return relativePathOf(f).split("/")[0];
    }

    private static String folderNameOf(FileUpload f) {
        String root = rootName(f);
        return root.isBlank() ? DEFAULT_FOLDER_NAME : root;
    }

    /** Relative path with the root folder segment removed. */
    private static String innerPath(String relativePath) {
        int i = relativePath.indexOf('/');
        return i < 0 ? "" : relativePath.substring(i + 1);
    }

    private static String cleanDirName(String value, String fallback) {
        String v = value == null ? "" : value.trim().replace('\\', '/');
        while (v.startsWith("/")) v = v.substring(1);
        while (v.endsWith("/")) v = v.substring(0, v.length() - 1);
        return v.isEmpty() || v.contains("/") || v.equals(".") || v.equals("..") ? fallback : v;
    }

    /* ----------------------------------------------------- folders on disk */

    private String usernameOf(String userId) throws IOException {
        User user = userDAO.findById(userId);
        if (user == null) throw new IOException("Unknown account");
        return user.getUsername();
    }

    /** uploads/username, never outside the storage root. */
    private Path userRoot(String username) throws IOException {
        if (!isSafeUsername(username)) throw new IOException("Invalid storage location");
        Path dir = storageRoot.resolve(username).normalize();
        if (!dir.startsWith(storageRoot) || dir.equals(storageRoot)) throw new IOException("Invalid storage location");
        return dir;
    }

    /** uploads/username/in, out or auto. */
    private Path areaDirectory(String userId, String area) throws IOException {
        Path root = userRoot(usernameOf(userId));
        if (AREA_ROOT.equals(area)) return root;
        return root.resolve(AREA_AUTO.equals(area) ? autoDirName : AREA_OUT.equals(area) ? outDirName : inDirName);
    }

    private Path userRootOrNull(String userId) {
        try {
            return userRoot(usernameOf(userId));
        } catch (IOException | RuntimeException e) {
            return null;
        }
    }

    /** Where a file lives, from where it is saved: in, out, auto, or else the top level of the account folder. */
    private String areaOf(FileUpload f, Path root) {
        if (root == null || f.getFilePath() == null || f.getFilePath().isBlank()) return AREA_IN;
        try {
            Path path = Paths.get(f.getFilePath()).toAbsolutePath().normalize();
            if (path.startsWith(root.resolve(inDirName))) return AREA_IN;
            if (path.startsWith(root.resolve(outDirName))) return AREA_OUT;
            if (path.startsWith(root.resolve(autoDirName))) return AREA_AUTO;
            if (path.startsWith(root)) return AREA_ROOT;
        } catch (InvalidPathException e) {
            // an unreadable saved path counts as "in"
        }
        return AREA_IN;
    }

    private Path locate(FileUpload file, String ownerId) throws IOException {
        return locate(file, userRoot(usernameOf(ownerId)));
    }

    /**
     * Finds a file on disk, always inside its owner's folder. The path saved in the database is
     * tried first; if the file is not there, it is looked up by its unique stored name.
     * Returns null when it cannot be found.
     */
    private Path locate(FileUpload file, Path root) {
        String stored = file.getStoredFileName();
        boolean storedNameUsable = stored != null && !stored.isBlank()
                && stored.equals(Paths.get(stored).getFileName().toString());   // a bare name, no folders

        List<Path> candidates = new ArrayList<>();
        if (file.getFilePath() != null && !file.getFilePath().isBlank()) {
            candidates.add(Paths.get(file.getFilePath()).toAbsolutePath().normalize());
        }
        if (storedNameUsable) {
            for (Path areaDir : List.of(root, root.resolve(inDirName), root.resolve(outDirName), root.resolve(autoDirName))) {
                candidates.add(areaDir.resolve(relativePathOf(file)).resolve(stored).normalize());
                candidates.add(areaDir.resolve(stored).normalize());
            }
        }
        for (Path candidate : candidates) {
            if (candidate.startsWith(root) && Files.isRegularFile(candidate)) return candidate;
        }

        if (storedNameUsable && Files.isDirectory(root)) {
            try (Stream<Path> walk = Files.walk(root)) {
                Optional<Path> hit = walk
                        .filter(p -> p.getFileName().toString().equals(stored) && Files.isRegularFile(p))
                        .findFirst();
                if (hit.isPresent()) {
                    log.info("Found {} at {} (database path was {})", stored, hit.get(), file.getFilePath());
                    return hit.get();
                }
            } catch (IOException e) {
                log.warn("Could not search {} for {}", root, stored, e);
            }
        }
        log.warn("File not found on disk: uploadId={}, stored name={}, database path={}",
                file.getUploadId(), stored, file.getFilePath());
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

    private static String extensionOf(String fileName) {
        int dot = fileName.lastIndexOf('.');
        String ext = dot > 0 ? fileName.substring(dot) : "";
        return ext.matches("\\.[A-Za-z0-9]{1,10}") ? ext : "";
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

    /** One file, sent by the background uploader. A folder upload sends newFolderId and "Folder/sub/file.txt" names. */
    public void uploadOne(MultipartFile file, String userId, String ip, String parentKey, String newFolderId)
            throws IOException {
        if (isUnnamed(file)) throw new IllegalArgumentException("Select a file.");
        Target target = targetFor(userId, parentKey);

        String folderId = target.folderId();
        if (folderId == null && newFolderId != null && !newFolderId.isBlank()) {
            try {
                folderId = UUID.fromString(newFolderId).toString();
            } catch (IllegalArgumentException e) {
                throw new IllegalArgumentException("Invalid folder id.");
            }
        }

        String path = safePath(file.getOriginalFilename());
        int slash = path.lastIndexOf('/');
        if (folderId == null && slash >= 0) {
            // a folder's file arrived without the id that ties its files together: refuse rather than lose the structure
            throw new IllegalArgumentException("Folder upload could not start. Reload the page and try again.");
        }
        String directory = folderId == null ? "" : join(target.directory(), slash < 0 ? "" : path.substring(0, slash));
        if (directory.length() > MAX_DIRECTORY_LENGTH) {
            throw new IllegalArgumentException("Folder path is too long.");
        }
        if (newTopLevelFolder(target)) rejectReservedName(directory);
        String name = checkName(path.substring(slash + 1));
        enforceLimits(userDAO.findById(userId), name, file.getSize());
        store(new Pending(file, name, directory),
                areaDirectory(userId, target.area()), userId, ip, folderId);
    }

    public List<DriveItem> getUploadHistory(String userId) {
        List<DriveItem> items = new ArrayList<>(getView(userId, AREA_IN).getItems());
        items.sort(Comparator.comparing(DriveItem::getUploadTime,
                Comparator.nullsLast(Comparator.reverseOrder())));
        return items;
    }

    private static String abbreviate(String value, int max) {
        if (value == null) return null;
        return value.length() <= max ? value : value.substring(0, max);
    }

    public static String whenText(LocalDateTime time) {
        return time == null ? "-" : WHEN.format(time);
    }

    public Download downloadSharedFile(FileUpload file) throws IOException {
        Path path = locate(file, file.getUserId());
        if (path == null) throw new IOException("File is missing on disk");
        return new Download(new UrlResource(path.toUri()), file.getFileName(), file.getFileType());
    }

    /** The key without "in/" or "auto/": what ShareService stores for a folder share. */
    public String normalizeKey(String path) {
        Location loc = parse(path);
        return loc == null || loc.folderId() == null ? "" : keyOf(loc.folderId(), loc.sub());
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