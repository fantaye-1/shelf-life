package com.shelflife.monitoring;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import org.junit.jupiter.api.Test;

class JobMetricsTest {

    private static final Instant FIRST = Instant.parse("2026-12-27T15:00:00Z");
    private static final Instant LATER = Instant.parse("2026-12-27T15:05:00Z");

    /** A clock the test moves forward. */
    private static final class TestClock extends Clock {
        Instant now = FIRST;

        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            throw new UnsupportedOperationException();
        }

        @Override
        public Instant instant() {
            return now;
        }
    }

    private final SimpleMeterRegistry registry = new SimpleMeterRegistry();
    private final TestClock clock = new TestClock();
    private final JobMetrics metrics = new JobMetrics(registry, clock);

    private long runs(String job, String outcome) {
        var timer = registry.find(JobMetrics.RUNS).tags("job", job, "outcome", outcome).timer();
        return timer == null ? 0 : timer.count();
    }

    private double lastSuccess(String job) {
        return registry.get(JobMetrics.LAST_SUCCESS).tag("job", job).gauge().value();
    }

    @Test
    void aSuccessfulRunIsCountedAndSetsTheLastSuccessTime() {
        String result = metrics.call("digest", () -> "done");

        assertThat(result).isEqualTo("done");
        assertThat(runs("digest", "success")).isEqualTo(1);
        assertThat(runs("digest", "failure")).isZero();
        assertThat(lastSuccess("digest")).isEqualTo(FIRST.getEpochSecond());
    }

    @Test
    void aFailedRunIsCountedThrowsTheSameErrorAndKeepsTheLastSuccessTime() {
        metrics.run("square.sales", () -> { });
        clock.now = LATER;
        IllegalStateException down = new IllegalStateException("Square is down");

        assertThatThrownBy(() -> metrics.run("square.sales", () -> {
            throw down;
        })).isSameAs(down);

        assertThat(runs("square.sales", "success")).isEqualTo(1);
        assertThat(runs("square.sales", "failure")).isEqualTo(1);
        assertThat(lastSuccess("square.sales")).isEqualTo(FIRST.getEpochSecond());
    }

    @Test
    void lastSuccessIsZeroUntilTheJobHasSucceeded() {
        assertThatThrownBy(() -> metrics.run("square.catalog", () -> {
            throw new IllegalStateException("no token");
        })).isInstanceOf(IllegalStateException.class);

        assertThat(lastSuccess("square.catalog")).isZero();
    }

    @Test
    void aLaterSuccessMovesTheTimeForward() {
        metrics.run("digest", () -> { });
        clock.now = LATER;
        metrics.run("digest", () -> { });

        assertThat(runs("digest", "success")).isEqualTo(2);
        assertThat(lastSuccess("digest")).isEqualTo(LATER.getEpochSecond());
    }

    @Test
    void jobsAreKeptApart() {
        metrics.run("square.catalog", () -> { });
        clock.now = LATER;
        metrics.run("square.sales", () -> { });

        assertThat(lastSuccess("square.catalog")).isEqualTo(FIRST.getEpochSecond());
        assertThat(lastSuccess("square.sales")).isEqualTo(LATER.getEpochSecond());
        assertThat(runs("square.catalog", "success")).isEqualTo(1);
        assertThat(runs("square.sales", "success")).isEqualTo(1);
    }
}
