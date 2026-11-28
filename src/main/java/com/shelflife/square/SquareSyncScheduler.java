package com.shelflife.square;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.event.EventListener;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;

/**
 * Syncs from Square once the app has started and then on a timer (every 30 minutes by default).
 * Does nothing until SQUARE_ACCESS_TOKEN is set. Turned off with
 * {@code shelflife.square.schedule-enabled=false}, which the test build does so tests drive the
 * sync directly.
 */
@Configuration
@EnableScheduling
@ConditionalOnProperty(name = "shelflife.square.schedule-enabled", havingValue = "true", matchIfMissing = true)
public class SquareSyncScheduler {

    private static final Logger log = LoggerFactory.getLogger(SquareSyncScheduler.class);

    private final SquareCatalogSync sync;
    private final SquareProperties properties;

    public SquareSyncScheduler(SquareCatalogSync sync, SquareProperties properties) {
        this.sync = sync;
        this.properties = properties;
    }

    @EventListener(ApplicationReadyEvent.class)
    void onStartup() {
        if (!properties.isConfigured()) {
            log.info("Square sync is off: set SQUARE_ACCESS_TOKEN to turn it on");
            return;
        }
        log.info("Square sync is on ({} environment)", properties.environment());
        run();
    }

    @Scheduled(cron = "${shelflife.square.sync-cron:0 */30 * * * *}", zone = "UTC")
    void run() {
        if (!properties.isConfigured()) {
            return;
        }
        try {
            sync.sync();
        } catch (SquareApiException e) {
            log.warn("Square sync failed: {}", e.getMessage());
        } catch (RuntimeException e) {
            log.error("Square sync failed", e);
        }
    }
}
