package com.shelflife.digest;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.shelflife.digest.DailyDigestJob.RunResult;
import com.shelflife.monitoring.JobMetrics;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import org.junit.jupiter.api.Test;

class DigestSchedulerTest {

    private static final Instant NOW = Instant.parse("2026-12-27T12:05:00Z");

    private final SimpleMeterRegistry registry = new SimpleMeterRegistry();
    private final DailyDigestJob job = mock(DailyDigestJob.class);
    private final DigestScheduler scheduler = new DigestScheduler(job,
            new JobMetrics(registry, Clock.fixed(NOW, ZoneOffset.UTC)), registry);

    private double emails(String outcome) {
        return registry.get(DigestScheduler.EMAILS).tag("outcome", outcome).counter().count();
    }

    @Test
    void sentAndFailedEmailsAreCountedAcrossRuns() {
        when(job.runDue()).thenReturn(new RunResult(2, 1), new RunResult(1, 0));

        scheduler.run();
        scheduler.run();

        assertThat(emails("sent")).isEqualTo(3);
        assertThat(emails("failed")).isEqualTo(1);
        assertThat(registry.get("shelflife.job").tags("job", "digest", "outcome", "success").timer().count())
                .isEqualTo(2);
        assertThat(registry.get("shelflife.job.last.success").tag("job", "digest").gauge().value())
                .isEqualTo(NOW.getEpochSecond());
    }

    @Test
    void bothEmailCountersStartAtZeroSoAMonitorSeesThemBeforeTheFirstEmail() {
        assertThat(emails("sent")).isZero();
        assertThat(emails("failed")).isZero();
    }
}
