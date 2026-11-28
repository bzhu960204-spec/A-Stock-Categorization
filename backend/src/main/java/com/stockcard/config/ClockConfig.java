package com.stockcard.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.time.Clock;

/**
 * The one clock the macro monitors read the time from (C13), so tests can fix it. It runs in the server's zone for wall-clock
 * timestamps; data windows take the New York date from it via {@code MarketDates.today(clock)}.
 */
@Configuration
public class ClockConfig {

    @Bean
    public Clock clock() {
        return Clock.systemDefaultZone();
    }
}
