package com.example.my_drive.service;

import com.example.my_drive.dao.ShareDAO;
import com.example.my_drive.model.ShareItem;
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
 * A new share is saved as QUEUED; when its turn comes it becomes SHARED (or FAILED).
 * Only SHARED items can be opened or downloaded by the recipient.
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

    public void submit(long shareId) {
        worker.execute(() -> complete(shareId));
    }

    /** After a restart, shares that were still waiting go back in the queue. */
    @EventListener(ApplicationReadyEvent.class)
    public void resume() {
        shareDAO.findQueuedIds().forEach(this::submit);
    }

    @PreDestroy
    void stop() {
        worker.shutdown();
    }

    private void complete(long shareId) {
        try {
            if (delayMillis > 0) Thread.sleep(delayMillis);

            ShareItem share = shareDAO.findRef(shareId);
            if (share == null) return;          // removed meanwhile (file, folder or account deleted)

            // A folder must still exist and still be the owner's. A file share is guaranteed by the
            // database: its row disappears together with the file.
            if (share.isFolder()) {
                fileService.prepareFolderZip(share.getOwnerId(), share.getFolderKey());
            }
            shareDAO.markShared(shareId);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();     // shutting down: it stays QUEUED and resumes on restart
        } catch (Exception e) {
            log.warn("Share {} failed", shareId, e);
            shareDAO.markFailed(shareId);
        }
    }
}