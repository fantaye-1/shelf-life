package com.shelflife.square;

import java.time.Clock;
import java.time.Duration;
import java.util.concurrent.atomic.AtomicBoolean;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.event.EventListener;
import org.springframework.scheduling.TaskScheduler;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;

/**
 * Syncs the catalog from Square once the app has started and then every 15 minutes (which also
 * reads the items' "Expiration date" field), and takes new Square sales off batches every 5 minutes.
 * A Square webhook about a catalog change makes the catalog sync run within seconds.
 * At startup it also makes sure Square items have that field.
 * Does nothing until SQUARE_ACCESS_TOKEN is set. Turned off with
 * {@code shelflife.square.schedule-enabled=false}, which the test build does so tests drive the
 * sync directly.
 */
@Configuration
@EnableScheduling
@ConditionalOnProperty(name = "shelflife.square.schedule-enabled", havingValue = "true", matchIfMissing = true)
public class SquareSyncScheduler {

    private static final Logger log = LoggerFactory.getLogger(SquareSyncScheduler.class);

    /** Square sends one event per saved change; waiting a little turns a burst of edits into one sync. */
    static final Duration WEBHOOK_DELAY = Duration.ofSeconds(5);

    private final SquareCatalogSync sync;
    private final SquareSalesSync sales;
    private final SquareProperties properties;
    private final SquareApi square;
    private final TaskScheduler scheduler;
    private final Clock clock;
    private final AtomicBoolean webhookSyncQueued = new AtomicBoolean();

    public SquareSyncScheduler(SquareCatalogSync sync, SquareSalesSync sales, SquareProperties properties,
            SquareApi square, TaskScheduler scheduler, Clock clock) {
        this.sync = sync;
        this.sales = sales;
        this.properties = properties;
        this.square = square;
        this.scheduler = scheduler;
        this.clock = clock;
    }

    @EventListener(ApplicationReadyEvent.class)
    void onStartup() {
        if (!properties.isConfigured()) {
            log.info("Square sync is off: set SQUARE_ACCESS_TOKEN to turn it on");
            return;
        }
        log.info("Square sync is on ({} environment)", properties.environment());
        try {
            square.ensureExpiryField();
        } catch (RuntimeException e) {
            log.warn("Could not add the Expiration date field to Square items: {}", e.getMessage());
        }
        run();
        runSales();
    }

    @Scheduled(cron = "${shelflife.square.sync-cron:0 */15 * * * *}", zone = "UTC")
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

    /**
     * Syncs soon after Square reports a catalog change. It runs on the scheduler's single thread, the same
     * one as the timed syncs, so two syncs never overlap.
     */
    @EventListener
    void onCatalogChanged(SquareCatalogChanged event) {
        if (webhookSyncQueued.compareAndSet(false, true)) {
            scheduler.schedule(() -> {
                // Cleared before reading, so a change made during this sync queues another one.
                webhookSyncQueued.set(false);
                run();
            }, clock.instant().plus(WEBHOOK_DELAY));
        }
    }

    /** Takes new Square sales off batches, every 5 minutes by default. */
    @Scheduled(cron = "${shelflife.square.sales-cron:30 */5 * * * *}", zone = "UTC")
    void runSales() {
        if (!properties.isConfigured()) {
            return;
        }
        try {
            sales.sync();
        } catch (SquareApiException e) {
            log.warn("Square sales sync failed: {}", e.getMessage());
        } catch (RuntimeException e) {
            log.error("Square sales sync failed", e);
        }
    }
}
