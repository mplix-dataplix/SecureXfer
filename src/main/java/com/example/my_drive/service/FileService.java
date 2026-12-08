package com.example.my_drive.service;

import com.example.my_drive.dao.FileDAO;
import com.example.my_drive.model.Crumb;
import com.example.my_drive.model.DriveItem;
import com.example.my_drive.model.DriveView;
import com.example.my_drive.model.FileUpload;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.Resource;
import org.springframework.core.io.UrlResource;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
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
import java.util.UUID;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

@Service
public class FileService {

    private static final Logger log = LoggerFactory.getLogger(FileService.class);

    private static final int MAX_NAME_LENGTH = 255;
    private static final int MAX_DIRECTORY_LENGTH = 500;
    private static final String DEFAULT_FOLDER_NAME = "Uploaded folder";
    private static final DateTimeFormatter WHEN =
            DateTimeFormatter.ofPattern("dd MMM yyyy, HH:mm", Locale.ENGLISH);

    public record Download(Resource resource, String fileName, String contentType) { }

    public record FolderZip(String zipName, String prefix, List<FileUpload> files) { }

    private record Pending(MultipartFile file, String fileName, String relativeDirectory) { }

    /** A location inside a folder: "folderId" or "folderId/sub/dir". */
    private record Location(String folderId, String sub) { }

    private record Target(String folderId, String directory) { }

    private final FileDAO fileDAO;
    private final Path storageRoot;

    public FileService(FileDAO fileDAO, @Value("${file.storage.location:uploads}") String storageLocation) {
        this.fileDAO = fileDAO;
        this.storageRoot = Paths.get(storageLocation).toAbsolutePath().normalize();
    }

    /* ------------------------------------------------------------------ upload */

    /** Loose files, into the open folder (parentKey) or the top level (blank parentKey). */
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
        return storeAll(pending, userId, ip, target.folderId());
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
        return storeAll(pending, userId, ip, folderId);
    }

    private Target targetFor(String userId, String parentKey) {
        Location loc = parse(parentKey);
        if (loc == null) return new Target(null, "");
        List<FileUpload> existing = fileDAO.findByFolderIdAndUserId(loc.folderId(), userId);
        if (existing.isEmpty()) throw new IllegalArgumentException("Folder not found.");
        return new Target(loc.folderId(), join(rootName(existing.get(0)), loc.sub()));
    }

    private int storeAll(List<Pending> pending, String userId, String ip, String folderId) throws IOException {
        if (pending.isEmpty()) throw new IllegalArgumentException("Select at least one file.");
        Path userDir = userDirectory(userId);
        for (Pending p : pending) {
            store(p, userDir, userId, ip, folderId);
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
        if (loc == null) throw new IllegalArgumentException("Folder not found.");
        List<FileUpload> files = filesUnder(loc, userId);
        if (files.isEmpty()) throw new IOException("Folder not found");

        String prefix = join(rootName(files.get(0)), loc.sub());
        String name = prefix.isEmpty() ? "folder" : prefix.substring(prefix.lastIndexOf('/') + 1);
        return new FolderZip(name, prefix, files);
    }

    /** Streams the zip straight to the output, so big folders never sit in memory. */
    public void writeZip(FolderZip zip, String userId, OutputStream out) throws IOException {
        int strip = zip.prefix().lastIndexOf('/') + 1;
        Set<String> used = new HashSet<>();
        try (ZipOutputStream zos = new ZipOutputStream(out)) {
            for (FileUpload f : zip.files()) {
                Path source = locate(f, userId);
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
        return locationOf(file);
    }

    public int deleteFolder(String userId, String path) {
        Location loc = parse(path);
        if (loc == null) throw new IllegalArgumentException("Folder not found.");   // never delete "everything"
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

    private void removeEmptyParents(Path dir, String userId) throws IOException {
        Path userDir = userDirectory(userId);
        while (dir != null && dir.startsWith(userDir) && !dir.equals(userDir)) {
            try {
                Files.delete(dir);          // only succeeds when empty
            } catch (IOException e) {
                break;
            }
            dir = dir.getParent();
        }
    }

    /** Removes everything a user stored on disk. Best effort: a problem is logged, not thrown. */
    public void deleteUserStorage(String userId) {
        try {
            Path dir = userDirectory(userId);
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
        } catch (IOException | IllegalArgumentException e) {
            log.warn("Could not remove the storage of user {}", userId, e);
        }
    }

    /* ----------------------------------------------------------- browsing view */

    /** Walks up to the nearest folder that still exists; "" means the top level. */
    public String nearestExistingPath(String userId, String path) {
        Location loc = parse(path);
        if (loc == null) return "";
        List<FileUpload> all = fileDAO.findByFolderIdAndUserId(loc.folderId(), userId);
        if (all.isEmpty()) return "";
        String sub = loc.sub();
        while (!sub.isEmpty() && !hasFilesUnder(all, sub)) {
            sub = parentOf(sub);
        }
        return keyOf(loc.folderId(), sub);
    }

    public DriveView getView(String userId, String path) {
        Location loc = parse(path);
        List<DriveItem> folders = new ArrayList<>();
        List<DriveItem> files = new ArrayList<>();
        List<Crumb> crumbs = new ArrayList<>();
        crumbs.add(new Crumb("My files", ""));

        if (loc == null) {
            Map<String, List<FileUpload>> grouped = new LinkedHashMap<>();
            for (FileUpload f : fileDAO.findByUserId(userId)) {
                if (f.getFolderId() == null) {
                    files.add(fileItem(f));
                } else {
                    grouped.computeIfAbsent(f.getFolderId(), id -> new ArrayList<>()).add(f);
                }
            }
            grouped.forEach((id, list) -> folders.add(folderItem(folderNameOf(list.get(0)), id, list)));
        } else {
            List<FileUpload> all = fileDAO.findByFolderIdAndUserId(loc.folderId(), userId);
            if (!all.isEmpty()) {
                crumbs.add(new Crumb(folderNameOf(all.get(0)), loc.folderId()));
                StringBuilder walked = new StringBuilder();
                for (String segment : loc.sub().isEmpty() ? new String[0] : loc.sub().split("/")) {
                    if (walked.length() > 0) walked.append('/');
                    walked.append(segment);
                    crumbs.add(new Crumb(segment, keyOf(loc.folderId(), walked.toString())));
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
                        folders.add(folderItem(child, keyOf(loc.folderId(), join(loc.sub(), child)), list)));
            }
        }

        Comparator<DriveItem> newestFirst = Comparator
                .comparing(DriveItem::getUploadTime, Comparator.nullsLast(Comparator.reverseOrder()))
                .thenComparing(DriveItem::getName, String.CASE_INSENSITIVE_ORDER);
        List<DriveItem> items = new ArrayList<>(folders);
        items.addAll(files);
        items.sort(newestFirst);
        return new DriveView(items, crumbs);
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
        item.setIpAddress(f.getIpAddress());
        return item;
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
        item.setIpAddress(files.get(0).getIpAddress());
        return item;
    }

    /* ----------------------------------------------------------------- helpers */

    public static String parentOf(String path) {
        if (path == null) return "";
        int i = path.lastIndexOf('/');
        return i < 0 ? "" : path.substring(0, i);
    }

    /** Parses "folderId" or "folderId/sub/dir"; blank means the top level (null). */
    private static Location parse(String path) {
        if (path == null || path.isBlank()) return null;
        String p = path.replace('\\', '/');
        int slash = p.indexOf('/');
        String id = slash < 0 ? p : p.substring(0, slash);
        String sub = slash < 0 ? "" : p.substring(slash + 1);
        try {
            id = UUID.fromString(id).toString();
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException("Folder not found.");
        }
        if (!sub.isEmpty()) sub = safePath(sub);
        return new Location(id, sub);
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

    private static String locationOf(FileUpload f) {
        return f.getFolderId() == null ? "" : keyOf(f.getFolderId(), innerPath(relativePathOf(f)));
    }

    private static String keyOf(String folderId, String sub) {
        return sub.isEmpty() ? folderId : folderId + "/" + sub;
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

    private Path userDirectory(String userId) throws IOException {
        Path dir = storageRoot.resolve(UUID.fromString(userId).toString()).normalize();
        if (!dir.startsWith(storageRoot)) throw new IOException("Invalid storage location");
        return dir;
    }

    /**
     * Finds a file on disk, always inside its owner's directory. The path saved in the database is
     * tried first; if the file is not there (storage moved, or saved by an older version of the app),
     * it is looked up by its unique stored name. Returns null when it cannot be found.
     */
    private Path locate(FileUpload file, String ownerId) throws IOException {
        Path userDir = userDirectory(ownerId);
        String stored = file.getStoredFileName();
        boolean storedNameUsable = stored != null && !stored.isBlank()
                && stored.equals(Paths.get(stored).getFileName().toString());   // a bare name, no folders

        List<Path> candidates = new ArrayList<>();
        if (file.getFilePath() != null && !file.getFilePath().isBlank()) {
            candidates.add(Paths.get(file.getFilePath()).toAbsolutePath().normalize());
        }
        if (storedNameUsable) {
            candidates.add(userDir.resolve(relativePathOf(file)).resolve(stored).normalize());
            candidates.add(userDir.resolve(stored).normalize());
        }
        for (Path candidate : candidates) {
            if (candidate.startsWith(userDir) && Files.isRegularFile(candidate)) return candidate;
        }

        if (storedNameUsable && Files.isDirectory(userDir)) {
            try (Stream<Path> walk = Files.walk(userDir)) {
                Optional<Path> hit = walk
                        .filter(p -> p.getFileName().toString().equals(stored) && Files.isRegularFile(p))
                        .findFirst();
                if (hit.isPresent()) {
                    log.info("Found {} at {} (database path was {})", stored, hit.get(), file.getFilePath());
                    return hit.get();
                }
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
        String directory = folderId == null ? "" : join(target.directory(), slash < 0 ? "" : path.substring(0, slash));
        if (directory.length() > MAX_DIRECTORY_LENGTH) {
            throw new IllegalArgumentException("Folder path is too long.");
        }
        store(new Pending(file, checkName(path.substring(slash + 1)), directory),
                userDirectory(userId), userId, ip, folderId);
    }

    public List<DriveItem> getUploadHistory(String userId) {
    List<DriveItem> items = new ArrayList<>(getView(userId, "").getItems());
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

        public String normalizeKey(String path) {
        Location loc = parse(path);
        return loc == null ? "" : keyOf(loc.folderId(), loc.sub());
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