package com.example.my_drive.service;

import com.example.my_drive.dao.ShareDAO;
import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Finishes shares in the background, one at a time, in the order they were requested.
 * A new share is saved as QUEUED; when its turn comes the file or folder is copied into the
 * recipient's out folder and the share becomes SHARED. If the copy cannot be made the share row is
 * removed again (there is no FAILED status), so the sender can simply share it again.
 * A share is identified by (recipient, filename).
 */
@Component
public class ShareQueue {

    private static final Logger log = LoggerFactory.getLogger(ShareQueue.class);

    private final ShareDAO shareDAO;
    private final FileService fileService;
    private final long delayMillis;
    private final ExecutorService worker = Executors.newSingleThreadExecutor(task -> {
        Thread thread = new Thread(task, "share-queue");
        thread.setDaemon(true);
        return thread;
    });

    /** app.share.delay-ms: leave at 0. Set e.g. 3000 while testing to watch items stay "Queued". */
    public ShareQueue(ShareDAO shareDAO, FileService fileService,
                      @Value("${app.share.delay-ms:0}") long delayMillis) {
        this.shareDAO = shareDAO;
        this.fileService = fileService;
        this.delayMillis = delayMillis;
    }

    public void submit(String recipient, String filename) {
        worker.execute(() -> complete(recipient, filename));
    }

    /** After a restart, shares that were still waiting go back in the queue. */
    @EventListener(ApplicationReadyEvent.class)
    public void resume() {
        shareDAO.findQueued().forEach(ref -> submit(ref.recipient(), ref.filename()));
    }

    @PreDestroy
    void stop() {
        worker.shutdown();
    }

    private void complete(String recipient, String filename) {
        try {
            if (delayMillis > 0) Thread.sleep(delayMillis);

            ShareDAO.CopyJob job = shareDAO.findCopyJob(recipient, filename);
            if (job == null) return;            // removed meanwhile (file, folder or account deleted)

            // Copies the item into the recipient's out folder; throws if it can't, and leaves nothing behind.
            fileService.copyToOut(job.sender(), job.recipient(), job.stamp(), job.filename(), job.folder());
            shareDAO.markShared(recipient, filename);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();     // shutting down: it stays QUEUED and resumes on restart
        } catch (Exception e) {
            log.warn("Share of {} to {} failed", filename, recipient, e);
            shareDAO.deleteQueued(recipient, filename);
        }
    }
}