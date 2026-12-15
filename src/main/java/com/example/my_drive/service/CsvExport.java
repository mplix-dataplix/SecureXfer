package com.example.my_drive.service;

import com.example.my_drive.model.FileHistoryItem;
import com.example.my_drive.model.ShareItem;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;

import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.List;

/** Turns share rows into a downloadable CSV file. */
public final class CsvExport {

    public enum Mode { SENT, RECEIVED, REPORT }

    private CsvExport() { }

    public static ResponseEntity<byte[]> download(String baseName, List<ShareItem> items, Mode mode) {
        return respond(baseName, build(items, mode));
    }

    /** Upload history. withUser adds the "Uploaded by" column (admin, all users). */
    public static ResponseEntity<byte[]> downloadFiles(String baseName, List<FileHistoryItem> items, boolean withUser) {
        StringBuilder sb = new StringBuilder("\uFEFF");
        if (withUser) row(sb, "SL No", "Name", "Type", "Size", "Uploaded by", "IP address", "Uploaded on", "Status");
        else          row(sb, "SL No", "Name", "Type", "Size", "IP address", "Uploaded on", "Status");
        int n = 1;
        for (FileHistoryItem f : items) {
            String sl = String.valueOf(n++);
            String type = f.isFolder() ? "Folder" : "File";
            if (withUser) row(sb, sl, f.getFileName(), type, f.getSizeText(), f.getUploadedBy(),
                    f.getIpAddress(), f.getUploadedText(), f.getStatusText());
            else          row(sb, sl, f.getFileName(), type, f.getSizeText(),
                    f.getIpAddress(), f.getUploadedText(), f.getStatusText());
        }
        return respond(baseName, sb.toString());
    }

    private static ResponseEntity<byte[]> respond(String baseName, String csv) {
        byte[] body = csv.getBytes(StandardCharsets.UTF_8);
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.attachment()
                        .filename(baseName + "-" + LocalDate.now() + ".csv").build().toString())
                .contentType(new MediaType("text", "csv", StandardCharsets.UTF_8))
                .header(HttpHeaders.CACHE_CONTROL, "no-store")
                .body(body);
    }

    private static String build(List<ShareItem> items, Mode mode) {
        StringBuilder sb = new StringBuilder("\uFEFF");   // BOM so Excel reads UTF-8 correctly

        switch (mode) {
            case SENT     -> row(sb, "SL No", "Name", "Size", "Shared with", "Shared on", "Status");
            case RECEIVED -> row(sb, "SL No", "Name", "Size", "Shared by", "Shared on", "Status");
            case REPORT   -> row(sb, "SL No", "Name", "Size", "Shared by", "Shared with", "Shared on", "Status");
        }

        int n = 1;
        for (ShareItem s : items) {
            String sl = String.valueOf(n++);
            switch (mode) {
                case SENT, RECEIVED -> row(sb, sl, s.getFileName(), s.getSizeText(), s.getUsername(),
                        s.getSharedText(), s.getStatusText());
                case REPORT -> row(sb, sl, s.getFileName(), s.getSizeText(), s.getOwnerName(),
                        s.getRecipientName(), s.getSharedText(), s.getStatusText());
            }
        }
        return sb.toString();
    }

    private static void row(StringBuilder sb, String... cells) {
        for (int i = 0; i < cells.length; i++) {
            if (i > 0) sb.append(',');
            sb.append(cell(cells[i]));
        }
        sb.append("\r\n");
    }

    private static String cell(String v) {
        if (v == null) return "";
        // File names are user-controlled: stop Excel treating them as formulas.
        if (!v.isEmpty() && "=+-@\t\r".indexOf(v.charAt(0)) >= 0) v = "'" + v;
        if (v.contains(",") || v.contains("\"") || v.contains("\n") || v.contains("\r")) {
            return "\"" + v.replace("\"", "\"\"") + "\"";
        }
        return v;
    }
}