package com.shelflife.square;

import com.shelflife.monitoring.JobMetrics;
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
 * A Square webhook about a catalog change makes the catalog sync run within seconds, and one about a
 * completed order does the same for the sales sync.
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

    /**
     * Longer for orders: Square's order search can take a few seconds to show a just-completed order. If it
     * still isn't there, the regular 5-minute sales sync (which reads back 15 minutes) picks it up.
     */
    static final Duration ORDER_WEBHOOK_DELAY = Duration.ofSeconds(10);

    private final SquareCatalogSync sync;
    private final SquareSalesSync sales;
    private final SquareProperties properties;
    private final SquareApi square;
    private final TaskScheduler scheduler;
    private final Clock clock;
    private final JobMetrics metrics;
    private final AtomicBoolean webhookSyncQueued = new AtomicBoolean();
    private final AtomicBoolean webhookSalesSyncQueued = new AtomicBoolean();

    public SquareSyncScheduler(SquareCatalogSync sync, SquareSalesSync sales, SquareProperties properties,
            SquareApi square, TaskScheduler scheduler, Clock clock, JobMetrics metrics) {
        this.sync = sync;
        this.sales = sales;
        this.properties = properties;
        this.square = square;
        this.scheduler = scheduler;
        this.clock = clock;
        this.metrics = metrics;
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
            metrics.run("square.catalog", sync::sync);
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
        queueOnce(webhookSyncQueued, WEBHOOK_DELAY, this::run);
    }

    /**
     * Takes sales off batches soon after Square reports a completed order. Same thread as the timed sales
     * sync, so they never overlap, and a burst of orders gives one sync.
     */
    @EventListener
    void onOrdersChanged(SquareOrdersChanged event) {
        queueOnce(webhookSalesSyncQueued, ORDER_WEBHOOK_DELAY, this::runSales);
    }

    private void queueOnce(AtomicBoolean queued, Duration delay, Runnable sync) {
        if (queued.compareAndSet(false, true)) {
            scheduler.schedule(() -> {
                // Cleared before reading, so a change made during this sync queues another one.
                queued.set(false);
                sync.run();
            }, clock.instant().plus(delay));
        }
    }

    /** Takes new Square sales off batches, every 5 minutes by default. */
    @Scheduled(cron = "${shelflife.square.sales-cron:30 */5 * * * *}", zone = "UTC")
    void runSales() {
        if (!properties.isConfigured()) {
            return;
        }
        try {
            metrics.run("square.sales", sales::sync);
        } catch (SquareApiException e) {
            log.warn("Square sales sync failed: {}", e.getMessage());
        } catch (RuntimeException e) {
            log.error("Square sales sync failed", e);
        }
    }
}
