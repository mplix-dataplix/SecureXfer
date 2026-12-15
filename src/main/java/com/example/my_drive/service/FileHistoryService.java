package com.example.my_drive.service;

import com.example.my_drive.dao.FileDAO;
import com.example.my_drive.dao.FileDAO.HistoryFilter;
import com.example.my_drive.model.FileHistoryItem;
import com.example.my_drive.model.FileUpload;
import com.example.my_drive.model.HistoryPage;
import com.example.my_drive.model.Stamp;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Set;

/** Upload history: every file and uploaded folder of a person, UPLOADED or DELETED. Admins can look at all users. */
@Service
public class FileHistoryService {

    private static final Set<String> SORTS = Set.of("date", "name", "size", "person", "ip", "status");
    private static final int EXPORT_LIMIT = 100_000;

    private final FileDAO fileDAO;

    public FileHistoryService(FileDAO fileDAO) {
        this.fileDAO = fileDAO;
    }

    public static String sortKey(String sort) {
        return sort != null && SORTS.contains(sort) ? sort : "date";
    }

    public static String sortDir(String dir) {
        return "asc".equalsIgnoreCase(dir) ? "asc" : "desc";
    }

    /** "UPLOADED", "DELETED", or "" for both. */
    public static String statusKey(String status) {
        if (status == null) return "";
        String s = status.trim().toUpperCase();
        return s.equals(FileDAO.UPLOADED) || s.equals(FileDAO.DELETED) || s.equals(FileDAO.OVERWRITTEN) ? s : "";
    }

    /**
     * @param username whose files to show; null = all users (admin page only: the controller decides)
     * @param person   admin page: part of an uploader's username; ignored when username is set
     */
    public HistoryPage<FileHistoryItem> getPage(String username, LocalDate from, LocalDate to, String person,
                                                String within, String status, String sort, String dir,
                                                int page, int size) {
        int pageSize = HistoryPage.SIZES.contains(size) ? size : HistoryPage.DEFAULT_SIZE;
        HistoryFilter filter = filter(username, from, to, person, within, status, null, sort, dir);
        int total = fileDAO.countHistory(filter);
        int pages = Math.max(1, (total + pageSize - 1) / pageSize);
        int current = Math.min(Math.max(page, 1), pages);
        List<FileHistoryItem> items = fileDAO.searchHistory(filter, pageSize, (current - 1) * pageSize)
                .stream().map(FileHistoryService::toItem).toList();
        return new HistoryPage<>(items, current, pageSize, total, pages);
    }

    /** Everything that matches (not just one page); with ids, only those rows. */
    public List<FileHistoryItem> getForExport(String username, LocalDate from, LocalDate to, String person,
                                              String within, String status, List<String> ids,
                                              String sort, String dir) {
        List<LocalDateTime> stamps = null;
        if (ids != null && !ids.isEmpty()) {
            stamps = ids.stream().map(Stamp::parse).filter(t -> t != null).distinct().toList();
        }
        HistoryFilter filter = filter(username, from, to, person, within, status, stamps, sort, dir);
        return fileDAO.searchHistory(filter, EXPORT_LIMIT, 0).stream().map(FileHistoryService::toItem).toList();
    }

    private static HistoryFilter filter(String username, LocalDate from, LocalDate to, String person,
                                        String within, String status, List<LocalDateTime> stamps,
                                        String sort, String dir) {
        LocalDateTime lower = from == null ? null : from.atStartOfDay();
        LocalDateTime since = since(within);
        if (since != null && (lower == null || since.isAfter(lower))) lower = since;
        LocalDateTime upper = to == null ? null : to.plusDays(1).atStartOfDay();
        String st = statusKey(status);
        return new HistoryFilter(username, username == null ? person : null, lower, upper,
                st.isEmpty() ? null : st, stamps, sortKey(sort), sortDir(dir).equals("asc"),
                Stamp.PREFIX_LENGTH + 1);
    }

    private static LocalDateTime since(String within) {
        if (within == null) return null;
        Duration d = switch (within) {
            case "1h"  -> Duration.ofHours(1);
            case "6h"  -> Duration.ofHours(6);
            case "1d"  -> Duration.ofDays(1);
            case "7d"  -> Duration.ofDays(7);
            case "30d" -> Duration.ofDays(30);
            default    -> null;
        };
        return d == null ? null : LocalDateTime.now().minus(d);
    }

    private static FileHistoryItem toItem(FileUpload f) {
        boolean folder = f.isFolderRow();
        FileHistoryItem item = new FileHistoryItem();
        item.setUploadId(Stamp.text(f.getUploadTimestamp()));
        item.setFolder(folder);
        item.setFileName(folder
                ? FileService.folderNameOf(f.getFilename().substring(0, f.getFilename().length() - 1))
                : FileService.fileNameOf(f.getFilename()));
        item.setSizeText(FileService.humanSize(f.getFileSize()));
        item.setUploadedBy(f.getUploadedBy());
        item.setIpAddress(f.getIpAddress() == null || f.getIpAddress().isBlank() ? "-" : f.getIpAddress());
        item.setUploadTime(f.getUploadTime());
        item.setUploadedText(FileService.whenText(f.getUploadTime()));
        item.setStatus(f.getStatus());
        return item;
    }
}