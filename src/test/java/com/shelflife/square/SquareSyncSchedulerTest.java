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

    private final SquareCatalogSync sync = mock(SquareCatalogSync.class);
    private final TaskScheduler tasks = mock(TaskScheduler.class);
    private final List<Runnable> queued = new ArrayList<>();
    private final List<Instant> startTimes = new ArrayList<>();

    private final SquareSyncScheduler scheduler = new SquareSyncScheduler(sync, mock(SquareSalesSync.class),
            new SquareProperties("token", "sandbox", null), mock(SquareApi.class), tasks,
            Clock.fixed(NOW, ZoneOffset.UTC));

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
}
