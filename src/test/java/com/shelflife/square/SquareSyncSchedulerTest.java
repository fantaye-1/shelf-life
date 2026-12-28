package com.shelflife.square;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.shelflife.monitoring.JobMetrics;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.scheduling.TaskScheduler;

class SquareSyncSchedulerTest {

    private static final Instant NOW = Instant.parse("2026-12-20T15:00:00Z");
    private static final SquareCatalogChanged CHANGED = new SquareCatalogChanged("SQ-ZMARKET");

    private static final SquareOrdersChanged ORDERED = new SquareOrdersChanged("SQ-ZMARKET");

    private final SquareCatalogSync sync = mock(SquareCatalogSync.class);
    private final SquareSalesSync sales = mock(SquareSalesSync.class);
    private final TaskScheduler tasks = mock(TaskScheduler.class);
    private final List<Runnable> queued = new ArrayList<>();
    private final List<Instant> startTimes = new ArrayList<>();

    private final SimpleMeterRegistry registry = new SimpleMeterRegistry();
    private final Clock clock = Clock.fixed(NOW, ZoneOffset.UTC);

    private final SquareSyncScheduler scheduler = new SquareSyncScheduler(sync, sales,
            new SquareProperties("token", "sandbox", null), mock(SquareApi.class), tasks,
            clock, new JobMetrics(registry, clock));

    @BeforeEach
    void setUp() {
        when(tasks.schedule(any(Runnable.class), any(Instant.class))).thenAnswer(call -> {
            queued.add(call.getArgument(0));
            startTimes.add(call.getArgument(1));
            return null;
        });
    }

    @Test
    void aBurstOfChangesQueuesOneSyncShortlyAfterTheFirst() {
        scheduler.onCatalogChanged(CHANGED);
        scheduler.onCatalogChanged(CHANGED);
        scheduler.onCatalogChanged(CHANGED);

        assertThat(startTimes).containsExactly(NOW.plus(SquareSyncScheduler.WEBHOOK_DELAY));
        verifyNoInteractions(sync);
        queued.get(0).run();
        verify(sync, times(1)).sync();
    }

    @Test
    void aChangeDuringTheSyncQueuesAnotherOne() {
        doAnswer(call -> {
            scheduler.onCatalogChanged(CHANGED);
            return null;
        }).when(sync).sync();

        scheduler.onCatalogChanged(CHANGED);
        queued.get(0).run();

        assertThat(queued).hasSize(2);
    }

    @Test
    void aFailedSyncDoesNotBlockLaterChanges() {
        doThrow(new IllegalStateException("Square is down")).when(sync).sync();

        scheduler.onCatalogChanged(CHANGED);
        queued.get(0).run();
        scheduler.onCatalogChanged(CHANGED);

        assertThat(queued).hasSize(2);
    }

    @Test
    void aBurstOfOrdersQueuesOneSalesSyncAndNoCatalogSync() {
        scheduler.onOrdersChanged(ORDERED);
        scheduler.onOrdersChanged(ORDERED);

        assertThat(startTimes).containsExactly(NOW.plus(SquareSyncScheduler.ORDER_WEBHOOK_DELAY));
        verifyNoInteractions(sales);
        queued.get(0).run();
        verify(sales, times(1)).sync();
        verifyNoInteractions(sync);
    }

    @Test
    void ordersAndCatalogChangesAreQueuedSeparately() {
        scheduler.onCatalogChanged(CHANGED);
        scheduler.onOrdersChanged(ORDERED);

        assertThat(queued).hasSize(2);
        queued.forEach(Runnable::run);
        verify(sync, times(1)).sync();
        verify(sales, times(1)).sync();
    }

    @Test
    void anOrderDuringTheSalesSyncQueuesAnotherAndAFailureBlocksNothing() {
        doAnswer(call -> {
            scheduler.onOrdersChanged(ORDERED);
            throw new IllegalStateException("Square is down");
        }).when(sales).sync();

        scheduler.onOrdersChanged(ORDERED);
        queued.get(0).run();
        assertThat(queued).hasSize(2);
        queued.get(1).run();

        assertThat(queued).hasSize(3);
    }

    @Test
    void eachSyncIsRecordedUnderItsOwnJobName() {
        doThrow(new IllegalStateException("Square is down")).when(sales).sync();

        scheduler.run();
        scheduler.runSales();

        assertThat(registry.get("shelflife.job").tags("job", "square.catalog", "outcome", "success").timer().count())
                .isEqualTo(1);
        assertThat(registry.get("shelflife.job").tags("job", "square.sales", "outcome", "failure").timer().count())
                .isEqualTo(1);
        assertThat(registry.get("shelflife.job.last.success").tag("job", "square.catalog").gauge().value())
                .isEqualTo(NOW.getEpochSecond());
        assertThat(registry.get("shelflife.job.last.success").tag("job", "square.sales").gauge().value())
                .isZero();
    }
}
