package com.example.my_drive.service;

import com.example.my_drive.dao.ShareDAO;
import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Finishes shares in the background, one at a time, in the order they were requested.
 * Each share has an event file; its name is shown in every log line. When its turn comes the item is
 * copied into the recipient's out folder and the share becomes SHARED. If the event is damaged or the
 * copy cannot be made, the share row is removed again, so it is never retried forever and the sender
 * can simply share it again. A share is identified by (recipient, filename).
 */
@Component
public class ShareQueue {

    private static final Logger log = LoggerFactory.getLogger(ShareQueue.class);

    private final ShareDAO shareDAO;
    private final FileService fileService;
    private final ShareEventStore eventStore;
    private final long delayMillis;
    private final ExecutorService worker = Executors.newSingleThreadExecutor(task -> {
        Thread thread = new Thread(task, "share-queue");
        thread.setDaemon(true);
        return thread;
    });

    /** app.share.delay-ms: leave at 0. Set e.g. 3000 while testing to watch items stay "Queued". */
    public ShareQueue(ShareDAO shareDAO, FileService fileService, ShareEventStore eventStore,
                      @Value("${app.share.delay-ms:0}") long delayMillis) {
        this.shareDAO = shareDAO;
        this.fileService = fileService;
        this.eventStore = eventStore;
        this.delayMillis = delayMillis;
    }

    /** eventName = the share's .evt file (null only for a share whose event cannot be found). */
    public void submit(String recipient, String filename, String eventName) {
        worker.execute(() -> complete(recipient, filename, eventName));
    }

    /** After a restart, shares that were still waiting go back in the queue, each with its own event file. */
    @EventListener(ApplicationReadyEvent.class)
    public void resume() {
        List<Path> damaged = new ArrayList<>();
        Map<String, Path> events = eventStore.index(damaged);
        damaged.forEach(f -> log.error("Damaged share event {} was skipped", f.getFileName()));
        shareDAO.findQueued().forEach(ref -> {
            Path event = events.get(ShareEventStore.key(outFolderOf(ref.recipient()), ref.filename()));
            submit(ref.recipient(), ref.filename(), event == null ? null : event.getFileName().toString());
        });
    }

    /** The recipient's out folder, as written in the event's destination ("" if the account is gone). */
    private String outFolderOf(String recipient) {
        try {
            return fileService.accountPaths(recipient)[1];
        } catch (RuntimeException e) {
            return "";
        }
    }

    @PreDestroy
    void stop() {
        worker.shutdown();
    }

    private void complete(String recipient, String filename, String eventName) {
        String label = eventName == null ? "(no event file)" : eventName;
        try {
            if (delayMillis > 0) Thread.sleep(delayMillis);

            if (eventName == null) {
                log.error("Share of {} to {} has no event file; removed so it can be shared again", filename, recipient);
                shareDAO.deleteQueued(recipient, filename);
                return;
            }
            try {
                eventStore.read(eventStore.resolve(eventName));
            } catch (IOException bad) {
                log.error("Share event {} is missing or damaged ({}); share removed, not retried", label, bad.getMessage());
                shareDAO.deleteQueued(recipient, filename);
                return;
            }

            ShareDAO.CopyJob job = shareDAO.findCopyJob(recipient, filename);   // only still-QUEUED shares
            if (job == null) {
                log.info("Share event {} skipped: already done or removed", label);
                return;
            }

            // Copies the item into the recipient's out folder; throws if it can't, and leaves nothing behind.
            fileService.copyToOut(job.sender(), job.recipient(), job.stamp(), job.filename(), job.folder());
            shareDAO.markShared(recipient, filename);
            log.info("Share event {} done: {} to {}", label, filename, recipient);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();     // shutting down: it stays QUEUED and resumes on restart
        } catch (Exception e) {
            log.warn("Share event {} failed ({} to {})", label, filename, recipient, e);
            shareDAO.deleteQueued(recipient, filename);
        }
    }
}