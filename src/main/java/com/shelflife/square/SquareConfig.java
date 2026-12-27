package com.shelflife.square;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Configuration;

@Configuration
@EnableConfigurationProperties({SquareProperties.class, SquareWebhookProperties.class, SquareTokenKeys.class})
class SquareConfig {
}
