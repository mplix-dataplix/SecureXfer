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

/** Turns admin report rows (shares and upload history) into a downloadable CSV file. */
public final class CsvExport {

    private CsvExport() { }

    /** Admin share report: every share, with sender and recipient. */
    public static ResponseEntity<byte[]> download(String baseName, List<ShareItem> items) {
        return respond(baseName, build(items));
    }

    /** Upload history of all users (admin). */
    public static ResponseEntity<byte[]> downloadFiles(String baseName, List<FileHistoryItem> items) {
        StringBuilder sb = new StringBuilder("\uFEFF");
        row(sb, "SL No", "Name", "Type", "Size", "Uploaded by", "IP address", "Uploaded on", "Status");
        int n = 1;
        for (FileHistoryItem f : items) {
            String sl = String.valueOf(n++);
            String type = f.isFolder() ? "Folder" : "File";
            row(sb, sl, f.getFileName(), type, f.getSizeText(), f.getUploadedBy(),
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

    private static String build(List<ShareItem> items) {
        StringBuilder sb = new StringBuilder("\uFEFF");   // BOM so Excel reads UTF-8 correctly
        row(sb, "SL No", "Name", "Size", "Shared by", "Shared with", "Shared on", "Status");
        int n = 1;
        for (ShareItem s : items) {
            row(sb, String.valueOf(n++), s.getFileName(), s.getSizeText(), s.getOwnerName(),
                    s.getRecipientName(), s.getSharedText(), s.getStatusText());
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