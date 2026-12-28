package com.shelflife.digest;

import com.shelflife.digest.DailyDigestJob.RunResult;
import com.shelflife.monitoring.JobMetrics;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;

/**
 * Runs the digest job on a timer, by default a few minutes past every hour (the job itself decides
 * which stores are due in their own time zone). Turned off with
 * {@code shelflife.digest.schedule-enabled=false}, which the test build does so tests drive the
 * job directly.
 * <p>
 * Each run is recorded as the {@code digest} job (see {@link JobMetrics}), and the emails it sent or
 * failed to send are counted in {@code shelflife.digest.emails} (tag {@code outcome} = sent / failed):
 * one store's failed email doesn't fail the run, so the run's own outcome would not show it.
 */
@Configuration
@EnableScheduling
@ConditionalOnProperty(name = "shelflife.digest.schedule-enabled", havingValue = "true", matchIfMissing = true)
public class DigestScheduler {

    static final String EMAILS = "shelflife.digest.emails";

    private final DailyDigestJob job;
    private final JobMetrics metrics;
    private final Counter sent;
    private final Counter failed;

    public DigestScheduler(DailyDigestJob job, JobMetrics metrics, MeterRegistry registry) {
        this.job = job;
        this.metrics = metrics;
        this.sent = emails(registry, "sent");
        this.failed = emails(registry, "failed");
    }

    private static Counter emails(MeterRegistry registry, String outcome) {
        return Counter.builder(EMAILS)
                .description("Morning digest emails")
                .tag("outcome", outcome)
                .register(registry);
    }

    @Scheduled(cron = "${shelflife.digest.cron:0 5 * * * *}", zone = "UTC")
    void run() {
        RunResult result = metrics.call("digest", job::runDue);
        sent.increment(result.sent());
        failed.increment(result.failed());
    }
}
