package com.shelflife.monitoring;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.shelflife.TestcontainersConfiguration;
import java.util.Arrays;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.actuate.observability.AutoConfigureObservability;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.web.servlet.MockMvc;

/**
 * /actuator/prometheus as a monitor reads it. Spring Boot turns metrics export off in tests unless asked,
 * hence {@link AutoConfigureObservability}.
 */
@SpringBootTest(properties = "APP_ENV=test-env")
@AutoConfigureMockMvc
@AutoConfigureObservability(tracing = false)
@Import(TestcontainersConfiguration.class)
class MetricsEndpointTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JobMetrics jobs;

    private String scrape() throws Exception {
        return mockMvc.perform(get("/actuator/prometheus"))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
    }

    private static String lineWith(String body, String... parts) {
        return Arrays.stream(body.split("\n"))
                .filter(line -> !line.startsWith("#"))
                .filter(line -> Arrays.stream(parts).allMatch(line::contains))
                .findFirst()
                .orElseThrow(() -> new AssertionError("No metric line with " + Arrays.toString(parts) + " in:\n" + body));
    }

    private static double value(String line) {
        return Double.parseDouble(line.substring(line.lastIndexOf(' ') + 1));
    }

    @Test
    void jobMetricsAreScrapedWithServiceAndEnvTags() throws Exception {
        jobs.run("endpoint.check", () -> { });

        String body = scrape();

        String runs = lineWith(body, "shelflife_job_seconds_count{", "job=\"endpoint.check\"", "outcome=\"success\"");
        assertThat(runs).contains("service=\"shelf-life-api\"").contains("env=\"test-env\"");
        assertThat(value(runs)).isEqualTo(1);
        String last = lineWith(body, "shelflife_job_last_success_seconds{", "job=\"endpoint.check\"");
        assertThat(value(last)).isPositive();
    }

    @Test
    void theAppsOwnHealthMetricsAreThereToo() throws Exception {
        String body = scrape();

        lineWith(body, "jvm_memory_used_bytes{");
        lineWith(body, "process_uptime_seconds{");
    }
}
