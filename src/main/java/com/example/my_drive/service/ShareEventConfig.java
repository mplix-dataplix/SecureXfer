package com.example.my_drive.service;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.nio.file.Path;
import java.nio.file.Paths;

/** Builds the event store from app.share.event-dir. A missing or unusable folder stops the app at startup. */
@Configuration
public class ShareEventConfig {

    @Bean
    public ShareEventStore shareEventStore(@Value("${app.share.event-dir:}") String eventDir,
                                           @Value("${file.storage.location:uploads}") String storage) {
        return create(eventDir, storage);
    }

    static ShareEventStore create(String eventDir, String storage) {
        if (eventDir == null || eventDir.isBlank()) {
            throw new IllegalStateException("Setting app.share.event-dir is missing. Set SHARE_EVENT_DIR "
                    + "(or app.share.event-dir) to a folder outside the storage folder.");
        }
        Path events = Paths.get(eventDir).toAbsolutePath().normalize();
        Path root = Paths.get(storage).toAbsolutePath().normalize();
        if (events.startsWith(root) || root.startsWith(events)) {
            throw new IllegalStateException("app.share.event-dir (" + events + ") must be outside the storage "
                    + "folder (" + root + "), so it can never clash with a user's folder.");
        }
        return new ShareEventStore(events);
    }
}