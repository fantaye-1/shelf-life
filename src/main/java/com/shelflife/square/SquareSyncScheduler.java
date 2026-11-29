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
 * Syncs the catalog from Square once the app has started and then every 15 minutes (which also
 * reads the items' "Expiration date" field), and takes new Square sales off batches every 5 minutes.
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

    private final SquareCatalogSync sync;
    private final SquareSalesSync sales;
    private final SquareProperties properties;
    private final SquareApi square;

    public SquareSyncScheduler(SquareCatalogSync sync, SquareSalesSync sales, SquareProperties properties,
            SquareApi square) {
        this.sync = sync;
        this.sales = sales;
        this.properties = properties;
        this.square = square;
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
