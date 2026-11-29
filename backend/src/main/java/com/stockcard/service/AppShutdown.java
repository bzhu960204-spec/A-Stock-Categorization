package com.stockcard.service;

import java.util.concurrent.atomic.AtomicBoolean;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.SpringApplication;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.stereotype.Component;

/**
 * Stops the application the clean way (D2c): closing the Spring context closes the connection pool, so H2 writes its
 * final state before the JVM exits. Killing the process instead can lose the last seconds of committed writes.
 */
@Component
public class AppShutdown {

    private static final Logger log = LoggerFactory.getLogger(AppShutdown.class);
    /** Lets the HTTP response of the request that asked for the shutdown go out first. */
    private static final long DELAY_MS = 300;

    private final ConfigurableApplicationContext context;
    private final AtomicBoolean requested = new AtomicBoolean();

    public AppShutdown(ConfigurableApplicationContext context) {
        this.context = context;
    }

    /** False when a shutdown is already under way. */
    public boolean request() {
        if (!requested.compareAndSet(false, true)) return false;
        log.info("Shutdown requested; closing the application context");
        Thread thread = new Thread(
                () -> {
                    try {
                        Thread.sleep(DELAY_MS);
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                    }
                    System.exit(SpringApplication.exit(context, () -> 0));
                },
                "app-shutdown");
        thread.setDaemon(false);
        thread.start();
        return true;
    }

    public long pid() {
        return ProcessHandle.current().pid();
    }
}
