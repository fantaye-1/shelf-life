package com.shelflife.logging;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.Arrays;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.context.annotation.Configuration;

/**
 * Checks the logging settings in application.yml: LOG_FORMAT switches the console between text and JSON.
 * Starts an empty context (no database) so only Spring Boot's logging setup and our application.yml run.
 */
@ExtendWith(OutputCaptureExtension.class)
class StructuredLoggingTest {

    private static final Logger log = LoggerFactory.getLogger(StructuredLoggingTest.class);
    private static final ObjectMapper JSON = new ObjectMapper();

    @Configuration(proxyBeanMethods = false)
    static class Empty {
    }

    @AfterEach
    void backToTextLogs() {
        // Logging is global to the JVM: set it up again with the defaults so later tests log as text.
        start().close();
    }

    @Test
    void logsAreReadableTextByDefault(CapturedOutput output) {
        try (ConfigurableApplicationContext ignored = start()) {
            log.info("plain line check");
        }

        String line = lineWith(output, "plain line check");
        assertThat(line).doesNotStartWith("{").contains("INFO");
    }

    @Test
    void logstashFormatPrintsOneJsonObjectPerLineWithServiceAndEnv(CapturedOutput output) throws Exception {
        try (ConfigurableApplicationContext ignored = start("LOG_FORMAT=logstash", "APP_ENV=production")) {
            log.warn("json line check");
        }

        JsonNode line = JSON.readTree(lineWith(output, "json line check"));
        assertThat(line.path("message").asText()).isEqualTo("json line check");
        assertThat(line.path("level").asText()).isEqualTo("WARN");
        assertThat(line.path("logger_name").asText()).isEqualTo(StructuredLoggingTest.class.getName());
        assertThat(line.path("@timestamp").asText()).isNotBlank();
        assertThat(line.path("service").asText()).isEqualTo("shelf-life-api");
        assertThat(line.path("env").asText()).isEqualTo("production");
    }

    @Test
    void envDefaultsToLocal(CapturedOutput output) throws Exception {
        try (ConfigurableApplicationContext ignored = start("LOG_FORMAT=logstash")) {
            log.info("default env check");
        }

        JsonNode line = JSON.readTree(lineWith(output, "default env check"));
        assertThat(line.path("env").asText()).isEqualTo("local");
    }

    @Test
    void stackTracesStayInsideTheirJsonLine(CapturedOutput output) throws Exception {
        try (ConfigurableApplicationContext ignored = start("LOG_FORMAT=logstash")) {
            log.error("failure check", new IllegalStateException("boom"));
        }

        JsonNode line = JSON.readTree(lineWith(output, "failure check"));
        assertThat(line.path("stack_trace").asText())
                .contains("IllegalStateException: boom")
                .contains("StructuredLoggingTest");
    }

    private static ConfigurableApplicationContext start(String... properties) {
        return new SpringApplicationBuilder(Empty.class)
                .web(WebApplicationType.NONE)
                .bannerMode(org.springframework.boot.Banner.Mode.OFF)
                .properties(properties)
                .run();
    }

    private static String lineWith(CapturedOutput output, String text) {
        return Arrays.stream(output.getOut().split("\\R"))
                .filter(l -> l.contains(text))
                .reduce((first, second) -> second)
                .orElseThrow(() -> new AssertionError("No log line with: " + text + "\n" + output.getOut()));
    }
}
