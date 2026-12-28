package com.shelflife.monitoring;

import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import java.time.Clock;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Supplier;
import org.springframework.stereotype.Component;

/**
 * Metrics for the background jobs (Square catalog sync, Square sales sync, morning digest), so a monitor
 * can tell when one stops working, which nobody would notice on the shelf for days.
 * <ul>
 *   <li>{@code shelflife.job} (timer, tags {@code job} and {@code outcome} = success / failure): how
 *       often each job ran, how long it took, and how often it failed.</li>
 *   <li>{@code shelflife.job.last.success} (gauge, seconds since 1970 UTC): when the job last finished
 *       without an error; 0 until it has. An alert on "now minus this is over an hour" catches a job that
 *       keeps failing or no longer runs.</li>
 * </ul>
 * Tags never name a store, so the number of series stays fixed.
 */
@Component
public class JobMetrics {

    static final String RUNS = "shelflife.job";
    static final String LAST_SUCCESS = "shelflife.job.last.success";

    private final MeterRegistry registry;
    private final Clock clock;
    private final Map<String, AtomicLong> lastSuccess = new ConcurrentHashMap<>();

    public JobMetrics(MeterRegistry registry, Clock clock) {
        this.registry = registry;
        this.clock = clock;
    }

    /** Runs the job and records it. An exception is recorded as a failure and thrown on unchanged. */
    public void run(String job, Runnable work) {
        call(job, () -> {
            work.run();
            return null;
        });
    }

    /** Like {@link #run}, for a job that returns a result. */
    public <T> T call(String job, Supplier<T> work) {
        AtomicLong last = lastSuccessOf(job);
        long start = System.nanoTime();
        String outcome = "failure";
        try {
            T result = work.get();
            outcome = "success";
            last.set(clock.instant().getEpochSecond());
            return result;
        } finally {
            Timer.builder(RUNS)
                    .description("Background job runs")
                    .tag("job", job)
                    .tag("outcome", outcome)
                    .register(registry)
                    .record(System.nanoTime() - start, TimeUnit.NANOSECONDS);
        }
    }

    private AtomicLong lastSuccessOf(String job) {
        return lastSuccess.computeIfAbsent(job, name -> {
            AtomicLong value = new AtomicLong();
            Gauge.builder(LAST_SUCCESS, value, AtomicLong::get)
                    .description("When the background job last finished without an error (0 = not yet)")
                    .baseUnit("seconds")
                    .tag("job", name)
                    .register(registry);
            return value;
        });
    }
}
